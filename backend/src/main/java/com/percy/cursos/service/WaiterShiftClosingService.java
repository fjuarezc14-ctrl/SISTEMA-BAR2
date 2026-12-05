package com.percy.cursos.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.WaiterShiftRequests;
import com.percy.cursos.dto.WaiterShiftResponse;
import com.percy.cursos.model.QrPaymentStatus;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.QrOrderPaymentRepository;

@Service
public class WaiterShiftClosingService {
    private final WaiterShiftService shifts;
    private final QrOrderPaymentRepository payments;
    private final QrOrderWorkflowService qrOrders;

    public WaiterShiftClosingService(WaiterShiftService shifts, QrOrderPaymentRepository payments,
            QrOrderWorkflowService qrOrders) {
        this.shifts = shifts;
        this.payments = payments;
        this.qrOrders = qrOrders;
    }

    @Transactional
    public WaiterShiftResponse.Shift close(Integer id, Usuario operator, WaiterShiftRequests.Close request) {
        var shift = shifts.requireClosable(id, operator);
        var ledger = shifts.ensurePaymentShift(shift);
        for (var payment : payments.findByWaiterShiftIdOrderByCollectedAtDescIdDesc(id)) {
            if (payment.getStatus() == QrPaymentStatus.COLLECTED_BY_WAITER) {
                qrOrders.settleLegacyPersonalOrder(payment, ledger, shift.getWaiter());
            }
        }
        return shifts.finish(shift, operator, request);
    }
}
