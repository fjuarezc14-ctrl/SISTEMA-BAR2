package com.percy.cursos.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import com.percy.cursos.dto.*;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.*;
import com.percy.cursos.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class OperationalRulesTest {
    private Usuario user(int id, String role) {
        Usuario user = new Usuario();
        user.setId(id);
        user.setRol(role);
        return user;
    }

    @Test
    void waiterCannotCloseAnotherWaitersSessionOrAnUnclaimedSession() {
        var sessions = mock(TableSessionRepository.class);
        var payments = mock(QrOrderPaymentRepository.class);
        var service = new TableSessionService(sessions, payments, null, null, null);
        var session = new TableSession();
        var waiter = user(2, "ROLE_MESERO");
        when(sessions.findById(8)).thenReturn(Optional.of(session));
        assertThrows(AccessDeniedException.class, () -> service.closeSession(8, waiter));
        session.setAssignedWaiter(user(3, "ROLE_MESERO"));
        assertThrows(AccessDeniedException.class, () -> service.closeSession(8, waiter));
        verifyNoInteractions(payments);
    }

    @Test
    void manualTableOpeningIsOwnedEvenBeforeTheFirstOrder() {
        var tables = mock(MesaRepository.class);
        var service = new MesaService(tables, mock(PedidoRepository.class), mock(TableSessionRepository.class), null);
        Mesa table = new Mesa();
        table.setId(1);
        table.setEstado("LIBRE");
        when(tables.findById(1)).thenReturn(Optional.of(table));
        var owner = user(1, "ROLE_MESERO");
        var other = user(2, "ROLE_MESERO");
        service.abrirMesa(1, owner);
        assertThrows(AccessDeniedException.class, () -> service.solicitarCuenta(1, other));
        assertThrows(AccessDeniedException.class, () -> service.liberarMesa(1, other));
        service.liberarMesa(1, owner);
        assertEquals("LIBRE", table.getEstado());
        assertNull(table.getOpenedByWaiterId());
    }

    @Test
    void waiterCannotCloseAnotherPersonalShift() {
        var shifts = mock(WaiterShiftRepository.class);
        var service = new WaiterShiftService(shifts, null, null, null, null, null);
        var owner = user(1, "ROLE_MESERO");
        var shift = new WaiterShift(owner, null);
        when(shifts.findById(5)).thenReturn(Optional.of(shift));
        assertThrows(AccessDeniedException.class, () -> service.requireClosable(5, user(2, "ROLE_MESERO")));
        assertSame(shift, service.requireClosable(5, owner));
    }

    @Test
    void posCheckoutRejectsForeignPaidAndQrOrdersAndAnInexactSplit() {
        var orders = mock(PedidoRepository.class);
        var sales = mock(VentaRepository.class);
        var cashier = mock(WaiterShiftService.class);
        var service = new VentaService(sales, orders, null, null, null, null, null, null, null, null, null, null, null, cashier);
        var order = new Pedido();
        order.setMesa(new Mesa());
        var waiter = user(1, "ROLE_MESERO");
        order.setUsuario(waiter);
        when(orders.findForCheckout(1)).thenReturn(Optional.of(order));
        var req = new CobrarVentaRequest();
        req.setPedidoId(1);
        assertThrows(AccessDeniedException.class, () -> service.cobrarCuenta(req, user(2, "ROLE_MESERO")));
        order.setEstado("PAGADO");
        assertThrows(ConflictException.class, () -> service.cobrarCuenta(req, waiter));
        order.setEstado("PENDIENTE");
        order.setOrderSource("QR_TABLE");
        assertThrows(ConflictException.class, () -> service.cobrarCuenta(req, waiter));
        order.setOrderSource("POS");
        order.setTotalAcumulado(BigDecimal.TEN);
        var cash = new ItemPagoRequest();
        cash.setMetodoPago("EFECTIVO");
        cash.setMontoPagado(new BigDecimal("4.00"));
        var plin = new ItemPagoRequest();
        plin.setMetodoPago("PLIN");
        plin.setMontoPagado(new BigDecimal("5.99"));
        req.setPagos(List.of(cash, plin));
        assertThrows(ConflictException.class, () -> service.cobrarCuenta(req, waiter));
        verifyNoInteractions(sales);
    }

    @Test
    void exactSplitCreatesOneSaleAndASecondCheckoutIsRejected() {
        var orders = mock(PedidoRepository.class);
        var sales = mock(VentaRepository.class);
        var shifts = mock(WaiterShiftService.class);
        var ledgerService = mock(TurnoCajaService.class);
        var receipts = mock(com.percy.cursos.service.comprobante.ComprobanteFactory.class);
        var tables = mock(MesaService.class);
        var service = new VentaService(sales, orders, null, tables, ledgerService, receipts, null, null,
                null, null, null, null, mock(ReceiptSeriesCounterService.class), shifts);
        var waiter = user(1, "ROLE_MESERO");
        var order = new Pedido();
        order.setUsuario(waiter);
        order.setMesa(new Mesa());
        order.setEstado("LISTO");
        order.setTotalAcumulado(BigDecimal.TEN);
        when(orders.findForCheckout(9)).thenReturn(Optional.of(order));
        var ledger = new TurnoCaja(waiter, BigDecimal.ZERO);
        when(shifts.paymentShift(waiter)).thenReturn(ledger);
        var req = new CobrarVentaRequest();
        req.setPedidoId(9);
        req.setTipoComprobante("TICKET");
        var cash = new ItemPagoRequest();
        cash.setMetodoPago("EFECTIVO");
        cash.setMontoPagado(new BigDecimal("4.01"));
        var yape = new ItemPagoRequest();
        yape.setMetodoPago("YAPE");
        yape.setMontoPagado(new BigDecimal("5.99"));
        req.setPagos(List.of(cash, yape));
        var receipt = new Venta();
        when(receipts.crear("TICKET", req, BigDecimal.TEN)).thenReturn(receipt);
        when(sales.saveAndFlush(receipt)).thenReturn(receipt);
        assertSame(receipt, service.cobrarCuenta(req, waiter));
        assertEquals(2, receipt.getPagos().size());
        assertEquals("PAGADO", order.getEstado());
        verify(ledgerService).acumularVentaEnTurno(ledger, "EFECTIVO", cash.getMontoPagado());
        verify(ledgerService).acumularVentaEnTurno(ledger, "YAPE", yape.getMontoPagado());
        assertThrows(ConflictException.class, () -> service.cobrarCuenta(req, waiter));
        verify(sales).saveAndFlush(receipt);
    }

    @Test
    void repeatPurchaseStopsBeforeAnyStockMovement() {
        var invoices = mock(CompraRepository.class);
        var suppliers = mock(ProveedorRepository.class);
        var products = mock(ProductoRepository.class);
        var service = new CompraService(invoices, suppliers, products, null);
        var supplier = new Proveedor();
        supplier.setId(4);
        when(suppliers.findForPurchase(4)).thenReturn(Optional.of(supplier));
        when(invoices.alreadyRegistered(4, "FACTURA", "F001-12")).thenReturn(true);
        var req = new RegistrarCompraRequest();
        req.setProveedorId(4);
        req.setNumeroFactura(" F001-12 ");
        assertThrows(ConflictException.class, () -> service.registrarCompra(req, null));
        verifyNoInteractions(products);
        verify(invoices, never()).save(any());
    }

    @Test
    void excessiveWasteAndActivationOfEmptyProductAreRejected() {
        var products = mock(ProductoRepository.class);
        var product = new Producto();
        product.setStockActual(2);
        when(products.findById(1)).thenReturn(Optional.of(product));
        var req = new RegistrarMermaRequest();
        req.setProductoId(1);
        req.setCantidad(3);
        assertThrows(ConflictException.class, () -> new CompraService(null, null, products, null).registrarMerma(req, null));
        assertEquals(2, product.getStockActual());
        product.setStockActual(0);
        assertThrows(ConflictException.class, () -> new ProductoService(products, null).cambiarDisponibilidad(1, true));
        verify(products, never()).save(any());
    }

    @Test
    void onlyDoorStaffLookupAcceptsShortReservationCode() {
        var reservations = mock(ReservationRepository.class);
        var service = new ReservationService(reservations, null, null, null, null, null);
        var reservation = new Reservation();
        reservation.setReservationCode("RES-ABC123");
        when(reservations.findByReservationCodeIgnoreCase("RES-ABC123")).thenReturn(Optional.of(reservation));
        when(reservations.findByQrToken("private-token")).thenReturn(Optional.of(reservation));
        assertThrows(ResourceNotFoundException.class, () -> service.getPublicByToken("RES-ABC123"));
        assertEquals("RES-ABC123", service.getPublicByToken("private-token").reservationCode());
        assertEquals(1, service.findReservationPass("RES-ABC123").size());
    }

    @Test
    void ticketPresaleRespectsAdmissionsAndOutstandingTicketsFromOtherTiers() {
        var tiers = mock(TicketTierRepository.class);
        var issued = mock(IssuedTicketRepository.class);
        var event = new BarEvent();
        event.setId(7);
        event.setStatus(BarEventStatus.ACTIVE);
        event.setCurrentAttendance(6);
        event.setMaxCapacity(10);
        var tier = new TicketTier("General", BigDecimal.TEN, 30);
        event.addTier(tier);
        when(tiers.findById(8)).thenReturn(Optional.of(tier));
        when(issued.countByTierEventIdAndStatus(7, IssuedTicketStatus.VALID)).thenReturn(4L);
        var service = new EventAndTicketService(mock(BarEventRepository.class), tiers, issued, null, null);
        var req = new IssueTicketsRequest(8, 1, null, null, null, null, null, false);
        assertThrows(ConflictException.class, () -> service.issueTickets(req, null, false));
        verify(issued, never()).save(any());
    }

    @Test
    void hostCannotInspectTheMainRegister() {
        var registers = mock(CashRegisterRepository.class);
        var register = new CashRegister();
        register.setCode("CAJA-01");
        when(registers.findById(3)).thenReturn(Optional.of(register));
        var service = new TurnoCajaService(null, null, registers, null, null);
        assertThrows(AccessDeniedException.class, () -> service.openingChecklist(3, user(5, "ROLE_HOST")));
    }
}
