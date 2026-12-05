package com.percy.cursos.service;

import java.math.BigDecimal;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.WaiterShiftRequests;
import com.percy.cursos.dto.WaiterShiftResponse;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.CashAuditEvent;
import com.percy.cursos.model.QrOrderPayment;
import com.percy.cursos.model.QrPaymentStatus;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.CashAuditEventRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.repository.WaiterShiftRepository;
import com.percy.cursos.util.CashDenominations;
import java.util.Map;

@Service
@Transactional
public class WaiterShiftService {
    private static final Logger log = LoggerFactory.getLogger(WaiterShiftService.class);
    private static final List<QrPaymentStatus> PENDING = List.of(
            QrPaymentStatus.PENDING_WAITER_CASH, QrPaymentStatus.PENDING_DIGITAL_VERIFY);

    private final WaiterShiftRepository shifts;
    private final UsuarioRepository users;
    private final QrOrderPaymentRepository payments;
    private final CashAuditEventRepository audit;
    private final TurnoCajaService cashShifts;

    public WaiterShiftService(WaiterShiftRepository shifts, UsuarioRepository users,
            QrOrderPaymentRepository payments, CashAuditEventRepository audit, TurnoCajaService cashShifts) {
        this.shifts = shifts;
        this.users = users;
        this.payments = payments;
        this.audit = audit;
        this.cashShifts = cashShifts;
    }

    public WaiterShiftResponse.Shift open(Usuario waiter, WaiterShiftRequests.Open request) {
        if (request.openingFloat() != null && request.openingFloat().signum() != 0) {
            throw new BadRequestException("El sencillo inicial lo registra el cajero después de abrir el turno.");
        }
        String denominations = validateCount(BigDecimal.ZERO, request.denominations());
        // El bloqueo del usuario serializa la comprobación incluso si todavía no existe ningún turno.
        if (users.touchVersion(waiter.getId(), waiter.getVersion()) == 0) {
            throw new ConflictException("Hay otra operación en curso. Actualiza e inténtalo de nuevo.");
        }
        if (shifts.findByWaiterIdAndStatus(waiter.getId(), WaiterShift.Status.OPEN).isPresent()) {
            throw new ConflictException("Ya tienes un turno de mozo abierto.");
        }
        WaiterShift shift = shifts.saveAndFlush(new WaiterShift(waiter, denominations));
        recordEvent(CashAuditEvent.Type.WAITER_SHIFT_OPENED, waiter, shift, BigDecimal.ZERO);
        return WaiterShiftResponse.Shift.from(shift);
    }

    @Transactional(readOnly = true)
    public WaiterShiftResponse current(Usuario waiter) {
        return shifts.findFirstByWaiterIdOrderByOpenedAtDescIdDesc(waiter.getId()).map(shift ->
                new WaiterShiftResponse(WaiterShiftResponse.Shift.from(shift),
                        payments.findByWaiterShiftIdOrderByCollectedAtDescIdDesc(shift.getId()).stream()
                                .map(qr -> new WaiterShiftResponse.Order(qr.getPedido().getId(),
                                        qr.getTableSession().getMesa().getNumeroMesa(), qr.getCollectedAt()))
                                .toList()))
                .orElseGet(() -> new WaiterShiftResponse(null, List.of()));
    }

    public void giveFloat(Integer shiftId, Usuario cashier, WaiterShiftRequests.FloatGrant request) {
        WaiterShift shift = findShift(shiftId);
        requireOpen(shift);
        if (shift.getFloatGivenBy() != null) {
            throw new ConflictException("Este turno ya tiene una entrega de sencillo registrada.");
        }
        String denominations = validateCount(request.openingFloat(), request.denominations());
        TurnoCaja cashierShift = cashShifts.requireOpenPhysicalShift(cashier);
        shift.giveFloat(cashier, request.openingFloat(), denominations);
        cashierShift.adjustWaiterCash(request.openingFloat().negate());
        audit.save(CashAuditEvent.waiterMovement(CashAuditEvent.Type.FLOAT_GIVEN, cashier, shift, cashierShift,
                request.openingFloat(), null));
        shifts.flush();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public WaiterShift recordCollection(Usuario waiter, QrOrderPayment payment) {
        WaiterShift shift = shifts.findByWaiterIdAndStatus(waiter.getId(), WaiterShift.Status.OPEN)
                .orElseThrow(() -> new ConflictException("Abre un turno de mozo antes de cobrar en mesa."));
        BigDecimal amount = payment.getCashAmount();
        BigDecimal received = payment.getCashReceived() == null ? amount : payment.getCashReceived();
        BigDecimal change = received.subtract(amount);
        if (change.signum() < 0 || amount.signum() <= 0) {
            throw new ConflictException("El efectivo recibido no coincide con el cobro de la orden.");
        }
        if (change.compareTo(shift.availableCash()) > 0) {
            throw new ConflictException("Sencillo insuficiente para entregar el vuelto.");
        }
        shift.recordCollection(received, change);
        return shift;
    }

    public WaiterShiftResponse.Shift close(Integer shiftId, Usuario operator, WaiterShiftRequests.Close request) {
        WaiterShift shift = findShift(shiftId);
        if (!"ROLE_ADMIN".equals(operator.getRol()) && !shift.getWaiter().getId().equals(operator.getId())) {
            throw new AccessDeniedException("No tienes permiso para cerrar este turno.");
        }
        requireOpen(shift);
        if (payments.existsByTableSessionAssignedWaiterIdAndStatusIn(shift.getWaiter().getId(), PENDING)) {
            throw new ConflictException("Resuelve los cobros QR pendientes antes de rendir el turno.");
        }
        String denominations = validateCount(request.countedCash(), request.denominations());
        shift.close(request.countedCash(), denominations);
        shifts.flush();
        recordEvent(CashAuditEvent.Type.WAITER_SHIFT_CLOSED, operator, shift, request.countedCash());
        return WaiterShiftResponse.Shift.from(shift);
    }

    private WaiterShift findShift(Integer id) {
        return shifts.findById(id).orElseThrow(() -> new ResourceNotFoundException("Turno de mozo no encontrado."));
    }

    private void requireOpen(WaiterShift shift) {
        if (shift.getStatus() != WaiterShift.Status.OPEN) {
            throw new ConflictException("Este turno de mozo ya no está abierto.");
        }
    }

    private String validateCount(BigDecimal declared, Map<String, BigDecimal> denominations) {
        if (denominations == null) return null;
        CashDenominations.Count count = CashDenominations.count(denominations);
        if (count.total().compareTo(declared) != 0) {
            throw new BadRequestException("El efectivo declarado no coincide con el conteo por denominación.");
        }
        return count.json();
    }

    private void recordEvent(CashAuditEvent.Type type, Usuario actor, WaiterShift shift, BigDecimal amount) {
        audit.save(new CashAuditEvent(type, actor, shift, amount));
        log.info("event=waiter_shift_updated action={} waiterShiftId={} actorId={}", type, shift.getId(), actor.getId());
    }
}
