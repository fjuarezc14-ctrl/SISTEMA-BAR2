package com.percy.cursos.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.CashAuditEventRepository;
import com.percy.cursos.repository.TurnoCajaRepository;
import com.percy.cursos.repository.WaiterShiftRepository;

class ShiftAutoCloseServiceTest {

    @Test
    void closesForgottenWaiterAndPhysicalShiftsWithoutInventingACount() {
        var waiterShifts = mock(WaiterShiftRepository.class);
        var cashShifts = mock(TurnoCajaRepository.class);
        var audit = mock(CashAuditEventRepository.class);
        var service = new ShiftAutoCloseService(waiterShifts, cashShifts, audit);

        Usuario waiter = new Usuario("Mesero", "mesero1", "x", null, "ROLE_MESERO");
        TurnoCaja ledger = new TurnoCaja(waiter, BigDecimal.TEN);
        WaiterShift personal = new WaiterShift(waiter, null);
        personal.setPaymentShift(ledger);
        Usuario cashier = new Usuario("Caja", "caja1", "x", null, "ROLE_ADMIN");
        TurnoCaja physical = new TurnoCaja(cashier, BigDecimal.ZERO);

        when(waiterShifts.findByStatuses(List.of(WaiterShift.Status.OPEN))).thenReturn(List.of(personal));
        when(cashShifts.findAllOpen()).thenReturn(List.of(physical));

        assertEquals(2, service.closeAllOpenShifts());
        assertEquals(WaiterShift.Status.FORCE_CLOSED, personal.getStatus());
        assertEquals("CERRADO", ledger.getEstado());
        assertEquals("CERRADO", physical.getEstado());
        assertNotNull(physical.getFechaCierre());
        assertEquals(null, physical.getConteoEfectivoCiego());
        verify(cashShifts).save(physical);
    }
}
