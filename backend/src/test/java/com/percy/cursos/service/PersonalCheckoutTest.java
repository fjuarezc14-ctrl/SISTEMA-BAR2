package com.percy.cursos.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.WaiterShift;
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

    private Usuario user(String role) {
        Usuario operator = mock(Usuario.class);
        when(operator.getRol()).thenReturn(role);
        when(operator.getId()).thenReturn(7);
        return operator;
    }
}
