package com.percy.cursos.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.WaiterShiftRequests;
import com.percy.cursos.dto.WaiterShiftResponse;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.BusinessProfile;
import com.percy.cursos.model.CashAuditEvent;
import com.percy.cursos.model.QrOrderPayment;
import com.percy.cursos.model.QrPaymentStatus;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.BusinessProfileRepository;
import com.percy.cursos.repository.CashAuditEventRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.PagoRepository;
import com.percy.cursos.model.Pago;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.repository.WaiterShiftRepository;
import com.percy.cursos.util.CashDenominations;
import java.util.Map;

@Service
@Transactional
public class WaiterShiftService {
    private static final Logger log = LoggerFactory.getLogger(WaiterShiftService.class);

    private final WaiterShiftRepository shifts;
    private final UsuarioRepository users;
    private final QrOrderPaymentRepository payments;
    private final CashAuditEventRepository audit;
    private final TurnoCajaService cashShifts;
    private final PagoRepository salesPayments;
    private final BusinessProfileRepository businessProfiles;

    public WaiterShiftService(WaiterShiftRepository shifts, UsuarioRepository users,
            QrOrderPaymentRepository payments, CashAuditEventRepository audit, TurnoCajaService cashShifts,
            PagoRepository salesPayments) {
        this(shifts, users, payments, audit, cashShifts, salesPayments, null);
    }

    @Autowired
    public WaiterShiftService(WaiterShiftRepository shifts, UsuarioRepository users,
            QrOrderPaymentRepository payments, CashAuditEventRepository audit, TurnoCajaService cashShifts,
            PagoRepository salesPayments, BusinessProfileRepository businessProfiles) {
        this.salesPayments = salesPayments;
        this.shifts = shifts;
        this.users = users;
        this.payments = payments;
        this.audit = audit;
        this.cashShifts = cashShifts;
        this.businessProfiles = businessProfiles;
    }

    public boolean isWaiterPersonalShiftEnabled() {
        if (businessProfiles == null) {
            return true;
        }
        return businessProfiles.findById(BusinessProfile.SINGLETON_ID)
                .map(bp -> Boolean.TRUE.equals(bp.getWaiterPersonalShiftEnabled()))
                .orElse(false);
    }

    public void requireWaiterCashAllowed(Usuario operator) {
        if (operator != null && "ROLE_MESERO".equals(operator.getRol()) && !isWaiterPersonalShiftEnabled()) {
            throw new AccessDeniedException("Los meseros no tienen permiso para cobrar; el cliente debe pagar en Caja.");
        }
    }

    public WaiterShiftResponse.Shift open(Usuario waiter, WaiterShiftRequests.Open request) {
        if (!isWaiterPersonalShiftEnabled()) {
            throw new ConflictException("Los turnos personales de mozo están desactivados en la configuración del negocio.");
        }
        BigDecimal openingFloat = request.openingFloat() == null ? BigDecimal.ZERO : request.openingFloat();
        String denominations = validateCount(openingFloat, request.denominations());
        // El bloqueo del usuario serializa la comprobación incluso si todavía no existe ningún turno.
        if (users.touchVersion(waiter.getId(), waiter.getVersion()) == 0) {
            throw new ConflictException("Hay otra operación en curso. Actualiza e inténtalo de nuevo.");
        }
        if (shifts.findFirstByWaiterIdOrderByOpenedAtDescIdDesc(waiter.getId())
                .filter(shift -> shift.getStatus() == WaiterShift.Status.OPEN
                        || shift.getStatus() == WaiterShift.Status.PENDING_HANDOVER).isPresent()) {
            throw new ConflictException("Cierra tu turno anterior desde Mi turno antes de abrir otro.");
        }
        WaiterShift shift = new WaiterShift(waiter, denominations);
        shift.setOpeningFloat(openingFloat);
        shift.setPaymentShift(cashShifts.openPersonalPaymentShift(waiter, openingFloat));
        shifts.saveAndFlush(shift);
        recordEvent(CashAuditEvent.Type.WAITER_SHIFT_OPENED, waiter, shift, openingFloat);
        return WaiterShiftResponse.Shift.from(shift);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public TurnoCaja paymentShift(Usuario operator) {
        requireWaiterCashAllowed(operator);
        if (!"ROLE_MESERO".equals(operator.getRol())) {
            var physical = cashShifts.findOpenShiftForUserForUpdate(operator);
            if (physical.isPresent()) return physical.get();
            if (!"ROLE_ADMIN".equals(operator.getRol())) return cashShifts.requireOpenShiftForOperator(operator);
        }
        var personal = shifts.findByWaiterIdAndStatus(operator.getId(), WaiterShift.Status.OPEN);
        if (personal.isPresent()) return ensurePaymentShift(personal.get());
        if ("ROLE_ADMIN".equals(operator.getRol())) {
            throw new ConflictException("Abre tu caja en Mi turno para poder cobrar.");
        }
        throw new ConflictException("Abre tu turno en Mi turno para cobrar tus mesas.");
    }

    public void linkPersonalPayment(QrOrderPayment payment, TurnoCaja ledger) {
        shifts.findByPaymentShiftId(ledger.getId()).ifPresent(payment::setWaiterShift);
    }

    TurnoCaja ensurePaymentShift(WaiterShift shift) {
        if (shift.getPaymentShift() == null) {
            shift.setPaymentShift(cashShifts.openPersonalPaymentShift(shift.getWaiter(), shift.getOpeningFloat()));
            shifts.flush();
        }
        return shift.getPaymentShift();
    }

    @Transactional(readOnly = true)
    public WaiterShiftResponse current(Usuario waiter) {
        return shifts.findFirstByWaiterIdOrderByOpenedAtDescIdDesc(waiter.getId()).map(shift ->
                new WaiterShiftResponse(WaiterShiftResponse.Shift.from(shift),
                        payments.findByWaiterShiftIdOrderByCollectedAtDescIdDesc(shift.getId()).stream()
                                .filter(qr -> qr.getStatus() != QrPaymentStatus.REJECTED)
                                .map(qr -> new WaiterShiftResponse.Order(qr.getPedido().getId(),
                                        qr.getTableSession().getMesa().getNumeroMesa(), qr.getSettledAt() != null
                                                ? qr.getSettledAt() : qr.getCollectedAt()))
                                .toList(), summarizePayments(shift)))
                .orElseGet(() -> new WaiterShiftResponse(null, List.of(), WaiterShiftResponse.Sales.empty()));
    }

    private WaiterShiftResponse.Sales summarizePayments(WaiterShift shift) {
        if (shift.getPaymentShift() == null) return WaiterShiftResponse.Sales.empty();
        List<Pago> entries = salesPayments.findValidByShiftIds(List.of(shift.getPaymentShift().getId()));
        Map<String, BigDecimal> amounts = new java.util.LinkedHashMap<>();
        for (String method : List.of("EFECTIVO", "YAPE", "PLIN", "TARJETA")) amounts.put(method, BigDecimal.ZERO);
        entries.forEach(payment -> amounts.merge(payment.getMetodoPago(), payment.getMontoPagado(), BigDecimal::add));
        var bySale = entries.stream().collect(Collectors.groupingBy(payment -> payment.getVenta().getId()));
        BigDecimal mixedTotal = bySale.values().stream()
                .filter(parts -> parts.stream().map(Pago::getMetodoPago).distinct().limit(2).count() == 2)
                .flatMap(List::stream)
                .map(Pago::getMontoPagado)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new WaiterShiftResponse.Sales(bySale.size(),
                amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add), amounts, mixedTotal);
    }

    public void giveFloat(Integer shiftId, Usuario cashier, WaiterShiftRequests.FloatGrant request) {
        WaiterShift shift = findShift(shiftId);
        requireOpen(shift);
        if (shift.getFloatGivenBy() != null || shift.getOpeningFloat().signum() != 0) {
            throw new ConflictException("Este turno ya tiene una entrega de sencillo registrada.");
        }
        String denominations = validateCount(request.openingFloat(), request.denominations());
        TurnoCaja cashierShift = cashShifts.requireOpenPhysicalShift(cashier);
        shift.giveFloat(cashier, request.openingFloat(), denominations);
        if (shift.getPaymentShift() != null) {
            shift.getPaymentShift().setFondoInicial(request.openingFloat());
        }
        cashierShift.adjustWaiterCash(request.openingFloat().negate());
        audit.save(CashAuditEvent.waiterMovement(CashAuditEvent.Type.FLOAT_GIVEN, cashier, shift, cashierShift,
                request.openingFloat(), null));
        shifts.flush();
    }

    WaiterShift requireClosable(Integer id, Usuario operator) {
        WaiterShift shift = findShift(id);
        if (!"ROLE_ADMIN".equals(operator.getRol()) && !shift.getWaiter().getId().equals(operator.getId())) {
            throw new AccessDeniedException("No tienes permiso para cerrar este turno.");
        }
        if (shift.getStatus() != WaiterShift.Status.PENDING_HANDOVER) requireOpen(shift);
        return shift;
    }

    WaiterShiftResponse.Shift finish(WaiterShift shift, Usuario operator, WaiterShiftRequests.Close request) {
        String denominations = validateCount(request.countedCash(), request.denominations());
        boolean requiresHandover = shift.getFloatGivenBy() != null
                && shift.getOpeningFloat() != null
                && shift.getOpeningFloat().compareTo(BigDecimal.ZERO) > 0;
        if (requiresHandover) {
            shift.finishPendingHandover(request.countedCash(), denominations);
        } else {
            shift.finishDirect(request.countedCash(), denominations);
        }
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
