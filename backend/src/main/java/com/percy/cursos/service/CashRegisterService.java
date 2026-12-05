package com.percy.cursos.service;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.CashRegisterCreateRequest;
import com.percy.cursos.dto.CashRegisterResponse;
import com.percy.cursos.dto.CashRegisterUpdateRequest;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.CashRegister;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.repository.CashRegisterRepository;
import com.percy.cursos.repository.TurnoCajaRepository;
import com.percy.cursos.util.InputSanitizer;

/**
 * Administración de cajas (Multicaja): alta, edición, baja y disponibilidad para abrir turno.
 */
@Service
@Transactional
public class CashRegisterService {

    private static final Logger log = LoggerFactory.getLogger(CashRegisterService.class);

    // Cajas de las que dependen otros módulos (migración, puerta, canal QR): no se pueden eliminar
    private static final Set<String> SYSTEM_REGISTER_CODES = Set.of(
            CashRegisterBootstrapService.DEFAULT_REGISTER_CODE,
            CashRegisterBootstrapService.DOOR_REGISTER_CODE,
            CashRegisterBootstrapService.DIGITAL_REGISTER_CODE,
            CashRegisterBootstrapService.PERSONAL_REGISTER_CODE);

    private final CashRegisterRepository cashRegisterRepository;
    private final TurnoCajaRepository turnoCajaRepository;

    public CashRegisterService(CashRegisterRepository cashRegisterRepository, TurnoCajaRepository turnoCajaRepository) {
        this.cashRegisterRepository = cashRegisterRepository;
        this.turnoCajaRepository = turnoCajaRepository;
    }

    /** Lista de cajas con su ocupación; las inactivas solo se incluyen si se solicitan. */
    @Transactional(readOnly = true)
    public List<CashRegisterResponse> list(boolean includeInactive) {
        List<CashRegister> registers = includeInactive
                ? cashRegisterRepository.findAllByOrderByCodeAsc()
                : cashRegisterRepository.findByActiveTrueOrderByCodeAsc();
        return registers.stream().map(this::toResponse).toList();
    }

    public CashRegisterResponse create(CashRegisterCreateRequest req) {
        String code = InputSanitizer.cleanCode(req.code());
        String name = requireText(req.name(), "El nombre de la caja es obligatorio");
        if (cashRegisterRepository.existsByCode(code)) {
            throw new ConflictException("Ya existe una caja con el código " + code);
        }
        CashRegister register = new CashRegister(code, name, InputSanitizer.cleanText(req.location()), req.isVirtual());
        CashRegister saved = cashRegisterRepository.save(register);
        log.info("event=cash_register_created id={} code={}", saved.getId(), code);
        return toResponse(saved);
    }

    public CashRegisterResponse update(Integer id, CashRegisterUpdateRequest req) {
        CashRegister register = findOrThrow(id);
        if (CashRegisterBootstrapService.PERSONAL_REGISTER_CODE.equals(register.getCode())
                && (!req.virtualChannel() || !req.active())) {
            throw new ConflictException("El canal de cobros directos debe permanecer activo y virtual.");
        }
        boolean deactivating = register.isActive() && !req.active();
        if (deactivating && findOpenShift(register).isPresent()) {
            throw new ConflictException("No se puede desactivar " + register.getCode() + " mientras tenga un turno abierto");
        }
        register.setName(requireText(req.name(), "El nombre de la caja es obligatorio"));
        register.setLocation(InputSanitizer.cleanText(req.location()));
        register.setVirtualChannel(req.virtualChannel());
        register.setActive(req.active());
        // Una solicitud anterior omite el campo; un nulo explícito elimina el fondo sugerido.
        if (req.hasSuggestedOpeningFloat()) {
            register.setSuggestedOpeningFloat(req.suggestedOpeningFloat());
        }
        if (req.openingTolerance() != null) {
            register.setOpeningTolerance(req.openingTolerance());
        }
        CashRegister saved = cashRegisterRepository.save(register);
        log.info("event=cash_register_updated id={} code={} active={}", saved.getId(), saved.getCode(), saved.isActive());
        return toResponse(saved);
    }

    /** Elimina una caja sin historial; con turnos registrados solo puede desactivarse (trazabilidad). */
    public void delete(Integer id) {
        CashRegister register = findOrThrow(id);
        if (SYSTEM_REGISTER_CODES.contains(register.getCode())) {
            throw new ConflictException("La caja " + register.getCode() + " es del sistema y no puede eliminarse; puedes desactivarla");
        }
        if (turnoCajaRepository.existsByCashRegisterId(id)) {
            throw new ConflictException("La caja " + register.getCode() + " tiene turnos registrados; desactívala en lugar de eliminarla");
        }
        cashRegisterRepository.delete(register);
        log.info("event=cash_register_deleted id={} code={}", id, register.getCode());
    }

    @Transactional(readOnly = true)
    public CashRegister findOrThrow(Integer id) {
        return cashRegisterRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Caja no encontrada"));
    }

    private Optional<TurnoCaja> findOpenShift(CashRegister register) {
        return turnoCajaRepository.findOpenByCashRegisterId(register.getId()).stream().findFirst();
    }

    private CashRegisterResponse toResponse(CashRegister r) {
        Optional<TurnoCaja> open = findOpenShift(r);
        return new CashRegisterResponse(
                r.getId(), r.getCode(), r.getName(), r.getLocation(), r.isVirtualChannel(), r.isActive(),
                SYSTEM_REGISTER_CODES.contains(r.getCode()), r.getCreatedAt(),
                open.isPresent(),
                open.map(TurnoCaja::getId).orElse(null),
                open.map(t -> t.getUsuario().getNombreCompleto()).orElse(null),
                open.map(TurnoCaja::getFechaApertura).orElse(null),
                r.getSuggestedOpeningFloat(), r.getOpeningTolerance());
    }

    private static String requireText(String value, String message) {
        String cleaned = InputSanitizer.cleanText(value);
        if (cleaned == null) {
            throw new BadRequestException(message);
        }
        return cleaned;
    }
}
