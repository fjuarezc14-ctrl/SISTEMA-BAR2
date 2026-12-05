package com.percy.cursos.service;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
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
import com.percy.cursos.model.WaiterHandover;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.CashAuditEventRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.WaiterHandoverRepository;
import com.percy.cursos.repository.WaiterShiftRepository;
import com.percy.cursos.util.InputSanitizer;

@Service
@Transactional
public class WaiterHandoverService {
    private static final Logger log = LoggerFactory.getLogger(WaiterHandoverService.class);

    private final WaiterShiftRepository shifts;
    private final WaiterHandoverRepository handovers;
    private final QrOrderPaymentRepository payments;
    private final CashAuditEventRepository audit;
    private final TurnoCajaService cashShifts;
    private final QrOrderWorkflowService qrOrders;
    private final PedidoService orders;

    public WaiterHandoverService(WaiterShiftRepository shifts, WaiterHandoverRepository handovers,
            QrOrderPaymentRepository payments, CashAuditEventRepository audit, TurnoCajaService cashShifts,
            QrOrderWorkflowService qrOrders, PedidoService orders) {
        this.shifts = shifts;
        this.handovers = handovers;
        this.payments = payments;
        this.audit = audit;
        this.cashShifts = cashShifts;
        this.qrOrders = qrOrders;
        this.orders = orders;
    }

    @Transactional(readOnly = true)
    public List<WaiterShiftResponse.Pending> pending() {
        return shifts.findByStatusOrderByClosedAtAscIdAsc(WaiterShift.Status.PENDING_HANDOVER).stream()
                .map(WaiterShiftResponse.Pending::from)
                .toList();
    }

    public WaiterShiftResponse.Shift receive(Integer id, Usuario cashier, WaiterShiftRequests.Receive request) {
        // La primera escritura reserva la rendición antes de leer o emitir ventas.
        if (shifts.claimHandover(id, WaiterShift.Status.PENDING_HANDOVER) == 0) {
            findShift(id);
            throw new ConflictException("Este turno ya no tiene una rendición pendiente.");
        }
        WaiterShift shift = findShift(id);
        TurnoCaja cashierShift = cashShifts.requireOpenPhysicalShift(cashier);
        String note = InputSanitizer.cleanText(request.note());

        WaiterHandover handover = handovers.save(new WaiterHandover(shift, cashier, cashierShift, note));
        for (QrOrderPayment payment : payments.findByWaiterShiftIdOrderByCollectedAtDescIdDesc(id)) {
            qrOrders.settleHandoverOrder(payment, handover, cashierShift, cashier);
        }

        // Las ventas ya incorporan el efectivo cobrado. Solo falta el sencillo devuelto y el descuadre.
        cashierShift.adjustWaiterCash(shift.getOpeningFloat().add(shift.getDifference()));
        shift.receive();
        audit.save(CashAuditEvent.waiterMovement(CashAuditEvent.Type.WAITER_HANDOVER, cashier, shift, cashierShift,
                shift.getCountedCash(), note));
        log.info("event=waiter_handover_received waiterShiftId={} cashierShiftId={} cashierId={}",
                id, cashierShift.getId(), cashier.getId());
        return WaiterShiftResponse.Shift.from(shift);
    }

    public WaiterShiftResponse.Shift forceClose(Integer id, Usuario actor, WaiterShiftRequests.ForceClose request) {
        String reason = InputSanitizer.cleanText(request.reason());
        if (reason == null) {
            throw new BadRequestException("Indica el motivo del cierre forzado.");
        }
        WaiterShift shift = findShift(id);
        if (shift.getStatus() != WaiterShift.Status.OPEN) {
            throw new ConflictException("Solo se puede forzar el cierre de un turno abierto.");
        }
        var ledger = shift.getPaymentShift();
        boolean hasPersonalSales = ledger != null && (
                ledger.getTotalEfectivoSistema().signum() != 0 || ledger.getTotalYapeSistema().signum() != 0
                        || ledger.getTotalTarjetaSistema().signum() != 0);
        if (hasPersonalSales || shift.availableCash().signum() != 0
                || !payments.findByWaiterShiftIdOrderByCollectedAtDescIdDesc(id).isEmpty()
                || payments.existsByTableSessionAssignedWaiterIdAndStatusIn(shift.getWaiter().getId(),
                        List.of(QrPaymentStatus.PENDING_WAITER_CASH, QrPaymentStatus.PENDING_DIGITAL_VERIFY))) {
            throw new ConflictException("Resuelve los cobros pendientes y registra un arqueo para rendir el efectivo.");
        }
        Usuario authorizer = orders.validarPinAdmin(request.adminPin(), actor.getUsername());
        shift.forceClose();
        shifts.flush();
        audit.save(CashAuditEvent.waiterMovement(CashAuditEvent.Type.FORCE_CLOSE, actor, shift, null, null, reason));
        log.info("event=waiter_shift_force_closed waiterShiftId={} actorId={} authorizerId={}",
                id, actor.getId(), authorizer.getId());
        return WaiterShiftResponse.Shift.from(shift);
    }

    private WaiterShift findShift(Integer id) {
        return shifts.findById(id).orElseThrow(() -> new ResourceNotFoundException("Turno de mozo no encontrado."));
    }
}
