package com.percy.cursos.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.AperturaCajaRequest;
import com.percy.cursos.dto.OpeningChecklist;
import com.percy.cursos.dto.CierreCajaRequest;
import com.percy.cursos.dto.ResumenPendientesCajaDTO;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.BusinessProfile;
import com.percy.cursos.model.CashRegister;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.BusinessProfileRepository;
import com.percy.cursos.repository.CashRegisterRepository;
import com.percy.cursos.repository.PedidoRepository;
import com.percy.cursos.repository.TurnoCajaRepository;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.repository.WaiterShiftRepository;

/**
 * Turnos de caja con arqueo ciego individual (Multicaja).
 *
 * Reglas:
 *  - Pueden coexistir varios turnos ABIERTO, siempre en cajas distintas.
 *  - Una caja admite como máximo 1 turno ABIERTO (serializado con bloqueo optimista sobre la caja).
 *  - Un cajero admite como máximo 1 turno ABIERTO (serializado con bloqueo optimista sobre el usuario).
 *  - Todo cobro se registra en el turno abierto del operador que lo ejecuta.
 */
@Service
@Transactional
public class TurnoCajaService {

    private static final Logger log = LoggerFactory.getLogger(TurnoCajaService.class);

    private final TurnoCajaRepository turnoCajaRepository;
    private final PedidoRepository pedidoRepository;
    private final CashRegisterRepository cashRegisterRepository;
    private final UsuarioRepository userRepository;
    private final CashOpeningService cashOpening;
    private final WaiterShiftRepository waiterShifts;
    private final BusinessProfileRepository businessProfiles;

    public TurnoCajaService(
            TurnoCajaRepository turnoCajaRepository,
            PedidoRepository pedidoRepository,
            CashRegisterRepository cashRegisterRepository,
            UsuarioRepository userRepository, CashOpeningService cashOpening) {
        this(turnoCajaRepository, pedidoRepository, cashRegisterRepository, userRepository, cashOpening, null, null);
    }

    @Autowired
    public TurnoCajaService(
            TurnoCajaRepository turnoCajaRepository,
            PedidoRepository pedidoRepository,
            CashRegisterRepository cashRegisterRepository,
            UsuarioRepository userRepository, CashOpeningService cashOpening,
            WaiterShiftRepository waiterShifts, BusinessProfileRepository businessProfiles) {
        this.turnoCajaRepository = turnoCajaRepository;
        this.pedidoRepository = pedidoRepository;
        this.cashRegisterRepository = cashRegisterRepository;
        this.userRepository = userRepository;
        this.cashOpening = cashOpening;
        this.waiterShifts = waiterShifts;
        this.businessProfiles = businessProfiles;
    }

    private static String soles(BigDecimal monto) {
        return "S/ " + (monto != null ? monto : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    // Cuentas sin cobrar: comandas activas en mesa (una por mesa) y ventas rápidas pendientes
    @Transactional(readOnly = true)
    public ResumenPendientesCajaDTO obtenerResumenPendientes() {
        List<String> detalle = new ArrayList<>();

        List<Pedido> enMesas = pedidoRepository.findActivosEnMesas();
        Set<Integer> mesas = new LinkedHashSet<>();
        for (Pedido p : enMesas) {
            if (mesas.add(p.getMesa().getId())) {
                detalle.add(p.getMesa().getNumeroMesa() + " (" + soles(p.getTotalAcumulado()) + ")");
            }
        }

        List<Pedido> rapidas = pedidoRepository.findVentasRapidasPendientes();
        for (Pedido p : rapidas) {
            String ref = p.getReferenciaCliente() != null ? " · " + p.getReferenciaCliente() : "";
            detalle.add("Venta Rápida #" + p.getId() + ref + " (" + soles(p.getTotalAcumulado()) + ")");
        }

        return new ResumenPendientesCajaDTO(mesas.size(), rapidas.size(), detalle);
    }

    // ---------------------------------------------------------------------------------------------
    // Consultas de turnos
    // ---------------------------------------------------------------------------------------------

    /** Turno físico abierto del operador, si existe (excluye el canal virtual CAJA-DIGITAL). */
    @Transactional(readOnly = true)
    public Optional<TurnoCaja> findOpenShiftForUser(Usuario user) {
        return turnoCajaRepository.findOpenByUserId(user.getId()).stream()
                .filter(TurnoCajaService::isPhysicalShift)
                .findFirst();
    }

    /**
     * Obtiene o abre automáticamente el turno del canal virtual CAJA-DIGITAL
     * para registrar pagos 100% digitales verificados desde QR sin bloquear cajas físicas.
     */
    public TurnoCaja getOrOpenDigitalChannelShift(Usuario operator) {
        CashRegister found = cashRegisterRepository.findByCode(CashRegisterBootstrapService.DIGITAL_REGISTER_CODE)
                .orElseThrow(() -> new ResourceNotFoundException("No existe el canal digital " + CashRegisterBootstrapService.DIGITAL_REGISTER_CODE));
        if (!found.isActive()) {
            throw new ConflictException("El canal digital " + describeRegister(found) + " está desactivado");
        }
        Optional<TurnoCaja> existing = turnoCajaRepository.findOpenByCashRegisterId(found.getId()).stream().findFirst();
        if (existing.isPresent()) {
            return existing.get();
        }
        // Lock atómico en BD sobre CAJA-DIGITAL: impide crear dos turnos virtuales simultáneos
        Long regVersion = found.getVersion() != null ? found.getVersion() : 0L;
        if (cashRegisterRepository.touchVersion(found.getId(), regVersion) == 0) {
            throw new ConflictException("El canal digital está siendo actualizado simultáneamente. Inténtalo de nuevo.");
        }
        return turnoCajaRepository.findOpenByCashRegisterId(found.getId()).stream()
                .findFirst()
                .orElseGet(() -> {
                    TurnoCaja shift = turnoCajaRepository.saveAndFlush(new TurnoCaja(operator, found, BigDecimal.ZERO));
                    log.info("event=digital_channel_shift_opened shiftId={} operator={}", shift.getId(), operator.getUsername());
                    return shift;
                });
    }

    public TurnoCaja openPersonalPaymentShift(Usuario operator, BigDecimal openingFloat) {
        CashRegister register = cashRegisterRepository.findByCode(CashRegisterBootstrapService.PERSONAL_REGISTER_CODE)
                .orElseThrow(() -> new ResourceNotFoundException("El canal de cobros directos no está configurado."));
        return turnoCajaRepository.save(new TurnoCaja(operator, register, openingFloat));
    }

    /** Turno abierto del operador bloqueado FOR UPDATE desde la primera lectura para serializar cobros concurrentes. */
    public Optional<TurnoCaja> findOpenShiftForUserForUpdate(Usuario user) {
        return turnoCajaRepository.findOpenByUserIdForUpdate(user.getId()).stream()
                .filter(TurnoCajaService::isPhysicalShift)
                .findFirst();
    }

    /** Turno abierto del operador o 409 si no tiene uno (requisito para cobrar). */
    public TurnoCaja requireOpenShiftForOperator(Usuario operator) {
        return findOpenShiftForUserForUpdate(operator)
                .orElseThrow(() -> new ConflictException(
                        "No tienes un turno de caja abierto. Abre tu turno en una caja libre para registrar cobros."));
    }

    /**
     * Turno que ve el operador en pantalla: el suyo. El Administrador sin turno propio supervisa
     * el último turno abierto del local (compatibilidad con el panel previo a Multicaja).
     */
    @Transactional(readOnly = true)
    public TurnoCaja obtenerTurnoActual(Usuario user, boolean isAdmin) {
        Optional<TurnoCaja> own = findOpenShiftForUser(user);
        if (own.isPresent()) {
            return own.get();
        }
        if (isAdmin) {
            return turnoCajaRepository.findAllOpen().stream()
                    .filter(TurnoCajaService::isPhysicalShift)
                    .findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("No hay ningún turno de caja abierto en este momento"));
        }
        throw new ResourceNotFoundException("No tienes un turno de caja abierto en este momento");
    }

    @Transactional(readOnly = true)
    public boolean hayTurnoAbierto(Usuario user) {
        return findOpenShiftForUser(user).isPresent();
    }

    @Transactional(readOnly = true)
    public TurnoCaja requireOpenPhysicalShift(Usuario operator) {
        TurnoCaja shift = requireOpenShiftForOperator(operator);
        if (!isPhysicalShift(shift)) {
            throw new ConflictException("Abre un turno en una caja física para mover efectivo.");
        }
        return shift;
    }

    @Transactional(readOnly = true)
    public boolean hasOpenDoorShift(Usuario user) {
        return findOpenShiftForUser(user).filter(TurnoCajaService::isDoorShift).isPresent();
    }

    @Transactional(readOnly = true)
    public TurnoCaja requireOpenDoorShift(Usuario operator) {
        TurnoCaja shift = requireOpenShiftForOperator(operator);
        if (!isDoorShift(shift)) {
            throw new ConflictException("Para vender entradas, abre tu turno en CAJA-PUERTA");
        }
        return shift;
    }

    private static boolean isDoorShift(TurnoCaja shift) {
        return shift.getCashRegister() != null
                && CashRegisterBootstrapService.DOOR_REGISTER_CODE.equals(shift.getCashRegister().getCode());
    }

    @Transactional(readOnly = true)
    public boolean anyShiftOpen() {
        return turnoCajaRepository.findAllOpen().stream()
                .anyMatch(t -> t.getCashRegister() == null || !t.getCashRegister().isVirtualChannel());
    }

    @Transactional(readOnly = true)
    public boolean isOperationOpenFor(Usuario operator) {
        if (anyShiftOpen()) {
            return true;
        }
        if (operator == null || waiterShifts == null || businessProfiles == null) {
            return false;
        }
        boolean personalEnabled = businessProfiles.findById(BusinessProfile.SINGLETON_ID)
                .map(bp -> Boolean.TRUE.equals(bp.getWaiterPersonalShiftEnabled()))
                .orElse(false);
        return personalEnabled && waiterShifts.findByWaiterIdAndStatus(operator.getId(), WaiterShift.Status.OPEN).isPresent();
    }

    @Transactional(readOnly = true)
    public List<TurnoCaja> listarHistorial() {
        return turnoCajaRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<TurnoCaja> findAllOpenShifts() {
        return turnoCajaRepository.findAllOpen();
    }

    // ---------------------------------------------------------------------------------------------
    // Apertura
    // ---------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public OpeningChecklist openingChecklist(Integer cashRegisterId, Usuario operator) {
        CashRegister register = cashRegisterRepository.findById(cashRegisterId)
                .orElseThrow(() -> new ResourceNotFoundException("La caja seleccionada no existe"));
        requireAuthorizedRegister(operator, register);
        if (!register.isActive() || register.isVirtualChannel()) {
            throw new ConflictException("Selecciona una caja física activa.");
        }
        return cashOpening.checklist(register);
    }

    public TurnoCaja abrirTurno(Usuario cajero, AperturaCajaRequest req) {
        // Lock atómico de fila sobre el usuario: impide que un mismo cajero abra 2 cajas físicas en paralelo
        Usuario lockedUser = userRepository.findById(cajero.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Operador no encontrado"));
        Long userVersion = lockedUser.getVersion() != null ? lockedUser.getVersion() : 0L;
        if (userRepository.touchVersion(lockedUser.getId(), userVersion) == 0) {
            throw new ConflictException("Ya hay una apertura de turno en curso para tu usuario. Actualiza e inténtalo de nuevo.");
        }

        findOpenShiftForUser(lockedUser).ifPresent(t -> {
            throw new ConflictException("Ya tienes un turno abierto en " + describeRegister(t.getCashRegister())
                    + ". Ciérralo antes de abrir otro.");
        });

        Integer registerId = req.getCashRegisterId();
        if (registerId == null) {
            registerId = "ROLE_HOST".equals(lockedUser.getRol())
                    ? cashRegisterRepository.findByCode(CashRegisterBootstrapService.DOOR_REGISTER_CODE)
                            .orElseThrow(() -> new ResourceNotFoundException("Caja de puerta no configurada")).getId()
                    : findFirstFreePhysicalRegisterId();
        }

        // Lock atómico de fila sobre la caja: si dos cajeros abren la misma caja al mismo tiempo, solo uno pasa
        CashRegister register = cashRegisterRepository.findById(registerId)
                .orElseThrow(() -> new ResourceNotFoundException("La caja seleccionada no existe"));
        requireAuthorizedRegister(lockedUser, register);
        if (register.isVirtualChannel()) {
            throw new ConflictException("Selecciona una caja física para abrir tu turno. El canal virtual se abre automáticamente para pagos QR.");
        }
        if (!register.isActive()) {
            throw new ConflictException("La caja " + describeRegister(register) + " está desactivada");
        }
        Long regVersion = register.getVersion() != null ? register.getVersion() : 0L;
        if (cashRegisterRepository.touchVersion(register.getId(), regVersion) == 0) {
            throw new ConflictException("La caja " + describeRegister(register) + " está siendo abierta por otro operador.");
        }
        ensureRegisterIsFree(register);

        TurnoCaja saved = cashOpening.open(lockedUser, register, req);
        log.info("event=cash_shift_opened shiftId={} register={} user={} openingFloat={}",
                saved.getId(), register.getCode(), lockedUser.getUsername(), req.getFondoInicial());
        return saved;
    }

    private static void requireAuthorizedRegister(Usuario operator, CashRegister register) {
        if ("ROLE_HOST".equals(operator.getRol()) && !CashRegisterBootstrapService.DOOR_REGISTER_CODE.equals(register.getCode())) {
            throw new org.springframework.security.access.AccessDeniedException("Puerta solo puede operar CAJA-PUERTA.");
        }
    }

    private Integer findFirstFreePhysicalRegisterId() {
        return cashRegisterRepository.findByActiveTrueOrderByCodeAsc().stream()
                .filter(r -> !r.isVirtualChannel())
                .filter(r -> turnoCajaRepository.findOpenByCashRegisterId(r.getId()).isEmpty())
                .map(CashRegister::getId)
                .findFirst()
                .orElseThrow(() -> new ConflictException(
                        "No hay cajas físicas libres en este momento. Espera a que se cierre un turno o pide al Administrador habilitar otra caja."));
    }

    private void ensureRegisterIsFree(CashRegister register) {
        turnoCajaRepository.findOpenByCashRegisterId(register.getId()).stream().findFirst().ifPresent(t -> {
            throw new ConflictException("La caja " + describeRegister(register) + " ya tiene un turno abierto por "
                    + t.getUsuario().getNombreCompleto());
        });
    }

    // ---------------------------------------------------------------------------------------------
    // Acumulados del sistema (arqueo ciego)
    // ---------------------------------------------------------------------------------------------

    public void acumularVentaEnTurno(TurnoCaja turno, String metodoPago, BigDecimal monto) {
        // QA-023: Bloqueo pesimista sobre TurnoCaja sin EntityManager.refresh() para preservar pagos mixtos en la misma tx
        TurnoCaja locked = turnoCajaRepository.findByIdForUpdate(turno.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Turno de caja no encontrado con ID: " + turno.getId()));
        if (!locked.isOpen()) {
            throw new ConflictException("El turno de caja ya fue cerrado.");
        }
        if ("EFECTIVO".equalsIgnoreCase(metodoPago)) {
            locked.setTotalEfectivoSistema(locked.getTotalEfectivoSistema().add(monto));
        } else if ("YAPE".equalsIgnoreCase(metodoPago) || "PLIN".equalsIgnoreCase(metodoPago)) {
            locked.setTotalYapeSistema(locked.getTotalYapeSistema().add(monto));
        } else if ("TARJETA".equalsIgnoreCase(metodoPago)) {
            locked.setTotalTarjetaSistema(locked.getTotalTarjetaSistema().add(monto));
        }
        turnoCajaRepository.saveAndFlush(locked);
    }

    // Anulación de venta: descuenta del turno lo que se había acumulado por ese método de pago
    public void revertirVentaEnTurno(TurnoCaja turno, String metodoPago, BigDecimal monto) {
        acumularVentaEnTurno(turno, metodoPago, monto.negate());
    }

    // ---------------------------------------------------------------------------------------------
    // Cierre con arqueo ciego
    // ---------------------------------------------------------------------------------------------

    public TurnoCaja cerrarTurnoConArqueoCiego(Usuario operator, boolean isAdmin, CierreCajaRequest req) {
        TurnoCaja turno = resolveShiftToClose(operator, isAdmin, req.getShiftId());
        if (turno.getCashRegister() != null
                && CashRegisterBootstrapService.PERSONAL_REGISTER_CODE.equals(turno.getCashRegister().getCode())) {
            throw new ConflictException("Cierra el turno personal desde Mi turno.");
        }

        // Candado de cuentas pendientes: solo aplica al cerrar la última caja física abierta,
        // porque mientras otra caja siga operando las cuentas aún pueden cobrarse allí
        if (isLastOpenPhysicalShift(turno)) {
            ResumenPendientesCajaDTO pendientes = obtenerResumenPendientes();
            if (pendientes.hayPendientes() && !Boolean.TRUE.equals(req.getForzarCierre())) {
                throw new ConflictException("Aún hay cuentas pendientes por liquidar (" + pendientes.getMesasAbiertas()
                        + " mesas abiertas, " + pendientes.getVentasRapidasPendientes()
                        + " ventas rápidas). Cóbralas antes de cerrar o confirma el cierre forzado.");
            }
            if (waiterShifts != null && !Boolean.TRUE.equals(req.getForzarCierre())) {
                long pendingHandovers = waiterShifts.findByStatuses(List.of(WaiterShift.Status.PENDING_HANDOVER)).stream()
                        .filter(ws -> ws.getFloatGivenBy() != null
                                && ws.getOpeningFloat() != null
                                && ws.getOpeningFloat().compareTo(BigDecimal.ZERO) > 0)
                        .count();
                if (pendingHandovers > 0) {
                    throw new ConflictException("Hay " + pendingHandovers
                            + " turno(s) de mozo pendiente(s) de rendición de sencillo. Recíbelos antes de cerrar la última caja o confirma cierre forzado.");
                }
            }
        }

        turno.setFechaCierre(LocalDateTime.now());
        turno.setConteoEfectivoCiego(req.getConteoEfectivoCiego());

        // El arqueo incluye el fondo, las ventas en efectivo y los movimientos de sencillo y rendición.
        BigDecimal efectivoEsperado = turno.getEfectivoEsperado();

        // Diferencia = Conteo Físico Real - Efectivo Esperado por el Sistema
        BigDecimal diferencia = req.getConteoEfectivoCiego().subtract(efectivoEsperado);
        turno.setDiferencia(diferencia);
        turno.setEstado("CERRADO");

        TurnoCaja saved = turnoCajaRepository.save(turno);
        log.info("event=cash_shift_closed shiftId={} register={} closedBy={} difference={}",
                saved.getId(), saved.getCashRegister() != null ? saved.getCashRegister().getCode() : "N/A",
                operator.getUsername(), diferencia);
        return saved;
    }

    private TurnoCaja resolveShiftToClose(Usuario operator, boolean isAdmin, Integer shiftId) {
        if (shiftId == null) {
            return findOpenShiftForUserForUpdate(operator)
                    .orElseThrow(() -> new ResourceNotFoundException("No tienes un turno de caja abierto para cerrar"));
        }
        TurnoCaja turno = turnoCajaRepository.findByIdForUpdate(shiftId)
                .orElseThrow(() -> new ResourceNotFoundException("Turno de caja no encontrado"));
        boolean own = turno.getUsuario().getId().equals(operator.getId());
        if (!own && !isAdmin) {
            throw new AccessDeniedException("Solo el Administrador puede cerrar el turno de otro cajero");
        }
        if (!turno.isOpen()) {
            throw new ConflictException("Este turno de caja ya fue cerrado");
        }
        return turno;
    }

    private boolean isLastOpenPhysicalShift(TurnoCaja closing) {
        return isPhysicalShift(closing) && turnoCajaRepository.findAllOpen().stream()
                .filter(t -> !t.getId().equals(closing.getId()))
                .noneMatch(TurnoCajaService::isPhysicalShift);
    }

    private static boolean isPhysicalShift(TurnoCaja shift) {
        return shift.getCashRegister() == null || !shift.getCashRegister().isVirtualChannel();
    }

    private static String describeRegister(CashRegister register) {
        return register == null ? "una caja sin asignar" : register.getCode() + " (" + register.getName() + ")";
    }
}
