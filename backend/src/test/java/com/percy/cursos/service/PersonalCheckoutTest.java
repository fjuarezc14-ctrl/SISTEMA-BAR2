package com.percy.cursos.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.model.Pago;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.Venta;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.PagoRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.WaiterShiftRepository;

class PersonalCheckoutTest {
    private final WaiterShiftRepository shifts = mock(WaiterShiftRepository.class);
    private final TurnoCajaService cash = mock(TurnoCajaService.class);
    private final WaiterShiftService service = new WaiterShiftService(shifts, null, null, null, cash, null);

    @Test
    void waiterChargesOnPersonalLedgerAndClosesWithOwnCashCount() {
        Usuario waiter = user("ROLE_MESERO");
        WaiterShift shift = new WaiterShift(waiter, null);
        shift.setOpeningFloat(BigDecimal.TEN);
        TurnoCaja ledger = new TurnoCaja(waiter, BigDecimal.TEN);
        ledger.setTotalEfectivoSistema(BigDecimal.valueOf(12));
        ledger.setTotalYapeSistema(BigDecimal.valueOf(8));
        shift.setPaymentShift(ledger);
        when(shifts.findByWaiterIdAndStatus(7, WaiterShift.Status.OPEN)).thenReturn(Optional.of(shift));

        assertSame(ledger, service.paymentShift(waiter));
        shift.finishDirect(BigDecimal.valueOf(22), null);
        assertEquals(WaiterShift.Status.CLOSED, shift.getStatus());
        assertEquals(0, shift.getDifference().signum());
        assertEquals("CERRADO", ledger.getEstado());
    }

    @Test
    void waiterWithoutShiftGetsPersonalOpeningMessage() {
        Usuario waiter = user("ROLE_MESERO");
        var error = assertThrows(ConflictException.class, () -> service.paymentShift(waiter));
        assertEquals("Abre tu turno en Mi turno para cobrar tus mesas.", error.getMessage());
    }

    @Test
    void administratorCanUsePersonalLedgerWithoutPhysicalRegister() {
        Usuario admin = user("ROLE_ADMIN");
        TurnoCaja ledger = new TurnoCaja(admin, BigDecimal.ZERO);
        WaiterShift shift = new WaiterShift(admin, null);
        shift.setPaymentShift(ledger);
        when(cash.findOpenShiftForUser(admin)).thenReturn(Optional.empty());
        when(shifts.findByWaiterIdAndStatus(7, WaiterShift.Status.OPEN)).thenReturn(Optional.of(shift));

        assertSame(ledger, service.paymentShift(admin));
    }

    @Test
    void mixedSalesAreReportedWithoutIncreasingTheTotal() {
        Usuario waiter = user("ROLE_MESERO");
        WaiterShift shift = new WaiterShift(waiter, null);
        TurnoCaja ledger = mock(TurnoCaja.class);
        when(ledger.getId()).thenReturn(21);
        shift.setPaymentShift(ledger);
        when(shifts.findFirstByWaiterIdOrderByOpenedAtDescIdDesc(7)).thenReturn(Optional.of(shift));
        var payments = mock(PagoRepository.class);
        var entries = List.of(
                payment(1, "EFECTIVO", 9), payment(1, "YAPE", 11),
                payment(2, "TARJETA", 5), payment(2, "TARJETA", 5));
        when(payments.findValidByShiftIds(List.of(21))).thenReturn(entries);
        var serviceWithPayments = new WaiterShiftService(shifts, null, mock(QrOrderPaymentRepository.class),
                null, cash, payments);

        var sales = serviceWithPayments.current(waiter).sales();
        assertEquals(2, sales.count());
        assertEquals(BigDecimal.valueOf(30), sales.total());
        assertEquals(BigDecimal.valueOf(20), sales.mixedTotal());
        assertEquals(BigDecimal.valueOf(9), sales.byMethod().get("EFECTIVO"));
        assertEquals(BigDecimal.valueOf(11), sales.byMethod().get("YAPE"));
        assertEquals(BigDecimal.TEN, sales.byMethod().get("TARJETA"));
    }

    private Pago payment(int saleId, String method, int amount) {
        Venta sale = mock(Venta.class);
        when(sale.getId()).thenReturn(saleId);
        Pago payment = new Pago(null, method, BigDecimal.valueOf(amount), null, null, null);
        payment.setVenta(sale);
        return payment;
    }

    private Usuario user(String role) {
        Usuario operator = mock(Usuario.class);
        when(operator.getRol()).thenReturn(role);
        when(operator.getId()).thenReturn(7);
        return operator;
    }
}
