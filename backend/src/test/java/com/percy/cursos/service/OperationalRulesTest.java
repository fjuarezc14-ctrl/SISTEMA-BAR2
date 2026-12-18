package com.percy.cursos.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import com.percy.cursos.dto.*;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.TableUnavailableException;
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
    void cashierCanBeRetainedButOnlyHostCanBeNewlyAssignedForReception() {
        var users = mock(UsuarioRepository.class);
        var roles = mock(RolRepository.class);
        var service = new UsuarioService(users, roles, null, null);
        var employee = user(1, "ROLE_CAJERO");
        employee.setUsername("historico");
        when(users.findById(1)).thenReturn(Optional.of(employee));
        when(roles.existsByNombre(anyString())).thenReturn(true);
        var dto = new UsuarioDTO();
        dto.setUsername("historico");
        dto.setRol("ROLE_CAJERO");
        dto.setPassword("password");
        assertThrows(BadRequestException.class, () -> service.crear(dto));
        dto.setPassword(null);
        service.actualizar(1, dto);
        assertEquals("ROLE_CAJERO", employee.getRol());
        dto.setRol("ROLE_HOST");
        service.actualizar(1, dto);
        assertEquals("ROLE_HOST", employee.getRol());
        dto.setRol("ROLE_CAJERO");
        assertThrows(BadRequestException.class, () -> service.actualizar(1, dto));
    }

    @Test
    void automaticBookingLocksOnlyRequestedZoneInIdOrderThenChecksOccupancy() {
        var tables = mock(MesaRepository.class);
        var bookings = mock(ReservationRepository.class);
        var service = new ReservationService(bookings, tables, null, mock(BarEventRepository.class),
                mock(ReservationZoneRepository.class), mock(ReservationPolicyRepository.class),
                mock(ReservationDateBlockRepository.class), null, null, null, null);
        var first = new Mesa("Z", 2, "LIBRE");
        first.setId(1);
        first.setZoneName("Terraza");
        var second = new Mesa("A", 3, "LIBRE");
        second.setId(2);
        second.setZoneName("Terraza");
        var other = new Mesa("B", 8, "LIBRE");
        other.setId(3);
        when(tables.findAllByOrderByNumeroMesaAsc()).thenReturn(List.of(second, other, first));
        var taken = new Reservation();
        taken.setAssignedTables(List.of(first, second));
        var time = java.time.LocalDate.now().plusDays(1).atTime(21, 30);
        when(bookings.findActiveTableReservationsBetween(time.minusMinutes(120), time.plusMinutes(120)))
                .thenReturn(List.of(taken));
        var request = new PublicReservationRequest("Ana", "900000001", time, 2, null, null, "Terraza",
                null, null, List.of(new PublicReservationRequest.GuestInput("Ana", null, true)));
        assertThrows(TableUnavailableException.class, () -> service.createDoorReservation(request, user(4, "ROLE_HOST")));
        var order = inOrder(tables, bookings);
        order.verify(tables).lockForReservation(1);
        order.verify(tables).lockForReservation(2);
        order.verify(bookings).findActiveTableReservationsBetween(time.minusMinutes(120), time.plusMinutes(120));
        verify(tables, never()).lockForReservation(3);
        verify(bookings, never()).save(any());
    }

    @Test
    void waiterCannotCloseAnotherWaitersSessionOrAnUnclaimedSession() {
        var sessions = mock(TableSessionRepository.class);
        var payments = mock(QrOrderPaymentRepository.class);
        var service = new TableSessionService(sessions, payments, null, null, null, null);
        var session = new TableSession();
        var waiter = user(2, "ROLE_MESERO");
        when(sessions.findByIdForUpdate(8)).thenReturn(Optional.of(session));
        assertThrows(AccessDeniedException.class, () -> service.closeSession(8, waiter));
        session.setAssignedWaiter(user(3, "ROLE_MESERO"));
        assertThrows(AccessDeniedException.class, () -> service.closeSession(8, waiter));
        verifyNoInteractions(payments);
    }

    @Test
    void sharedScanOccupiesAndEmptyUnclaimedSessionCanBeReleased() {
        var tables = mock(MesaRepository.class);
        var sessions = mock(TableSessionRepository.class);
        var payments = mock(QrOrderPaymentRepository.class);
        var details = mock(DetallePedidoRepository.class);
        var table = new Mesa();
        table.setId(1);
        table.setEstado("LIBRE");
        table.setQrEnabled(true);
        when(tables.findByQrToken("qr")).thenReturn(Optional.of(table));
        when(tables.findById(1)).thenReturn(Optional.of(table));
        when(sessions.save(any(TableSession.class))).thenAnswer(call -> {
            TableSession session = call.getArgument(0);
            session.setId(2);
            when(sessions.findCurrentByMesaId(1)).thenReturn(Optional.of(session));
            return session;
        });
        var kiosk = new PublicKioskService(tables, null, null, sessions, null, payments, null, null, null, null, null);
        var entry = kiosk.enterTableByQrToken("qr");
        assertNotNull(entry.sessionToken());
        assertEquals("OCUPADA", table.getEstado());
        assertEquals(entry.sessionToken(), kiosk.enterTableByQrToken("qr").sessionToken());
        var service = new MesaService(tables, mock(PedidoRepository.class), details, sessions, payments);
        var waiter = user(4, "ROLE_MESERO");
        var session = sessions.findCurrentByMesaId(1).orElseThrow();
        when(details.existsUndeliveredByMesaId(1)).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.liberarMesa(1, waiter));
        service.liberarMesaForzado(1, waiter);
        assertEquals(TableSessionStatus.WAITING_WAITER, session.getStatus());
        when(details.existsUndeliveredByMesaId(1)).thenReturn(false);
        service.liberarMesa(1, waiter);
        assertEquals(TableSessionStatus.CLOSED, session.getStatus());
        assertEquals("LIBRE", table.getEstado());
    }

    @Test
    void batchDispatchValidatesAllRoundsBeforeChangingEither() {
        var details = mock(DetallePedidoRepository.class);
        var service = new PedidoService(null, details, mock(MesaRepository.class), null, null, null, null, null, null);
        var owner = user(1, "ROLE_MESERO");
        var other = user(2, "ROLE_MESERO");
        var first = new DetallePedido(new Producto(), 1, BigDecimal.TEN, null);
        var second = new DetallePedido(new Producto(), 1, BigDecimal.TEN, null);
        for (var item : List.of(first, second)) {
            var order = new Pedido();
            order.setEstado("PAGADO");
            order.setUsuario(owner);
            order.addDetalle(item);
            item.setEstadoPreparacion("LISTO");
        }
        when(details.findPorMesaYEstado(1, "LISTO")).thenReturn(List.of(first, second));
        second.getPedido().setUsuario(other);
        assertThrows(AccessDeniedException.class, () -> service.recogerListosPorMesa(1, owner));
        assertEquals("LISTO", first.getEstadoPreparacion());
        second.getPedido().setUsuario(owner);
        service.recogerListosPorMesa(1, owner);
        assertEquals("RECOGIDO", first.getEstadoPreparacion());
        assertEquals("RECOGIDO", second.getEstadoPreparacion());
        when(details.findPorMesaYEstado(1, "RECOGIDO")).thenReturn(List.of(first, second));
        assertThrows(AccessDeniedException.class, () -> service.entregarRecogidosPorMesa(1, other));
        service.entregarRecogidosPorMesa(1, owner);
        for (var item : List.of(first, second)) {
            assertEquals("ENTREGADO", item.getEstadoPreparacion());
            assertEquals("PAGADO", item.getPedido().getEstado());
        }
    }

    @Test
    void manualTableOpeningIsOwnedEvenBeforeTheFirstOrder() {
        var tables = mock(MesaRepository.class);
        var service = new MesaService(tables, mock(PedidoRepository.class),
                mock(DetallePedidoRepository.class), mock(TableSessionRepository.class), null);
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
        var policies = mock(com.percy.cursos.repository.ReservationPolicyRepository.class);
        when(policies.findById(any())).thenReturn(Optional.empty());
        var service = new ReservationService(reservations, null, null, null, null, policies, null, null, null, null, null);
        var reservation = new Reservation();
        reservation.setReservationDateTime(java.time.LocalDateTime.now());
        var policy = new ReservationPolicy();
        policy.setOpenDays(java.time.LocalDate.now().getDayOfWeek().name());
        policy.setOpeningTime("00:00");
        policy.setDoorToleranceMinutes(0);
        when(policies.findById(any())).thenReturn(Optional.of(policy));
        reservation.setReservationCode("RES-ABC123");
        when(reservations.findByReservationCodeIgnoreCase("RES-ABC123")).thenReturn(Optional.of(reservation));
        when(reservations.findByQrToken("private-token")).thenReturn(Optional.of(reservation));
        assertThrows(ResourceNotFoundException.class, () -> service.getPublicByToken("RES-ABC123"));
        assertEquals("RES-ABC123", service.getPublicByToken("private-token").reservationCode());
        assertEquals(1, service.findReservationPass("RES-ABC123", user(4, "ROLE_HOST"), null).size());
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

    @Test
    void voidingDeliveredSaleDoesNotRestockDeliveredCocktailAndDoesNotReduceUsedTicketAttendance() {
        var ventas = mock(VentaRepository.class);
        var pedidos = mock(PedidoRepository.class);
        var pedidoService = mock(PedidoService.class);
        var turnoService = mock(TurnoCajaService.class);
        var productos = mock(ProductoRepository.class);
        var anulaciones = mock(AnulacionRepository.class);
        var tickets = mock(IssuedTicketRepository.class);
        var tiers = mock(TicketTierRepository.class);
        var events = mock(BarEventRepository.class);
        var qrPayments = mock(QrOrderPaymentRepository.class);

        var service = new VentaService(ventas, pedidos, pedidoService, null, turnoService,
                null, productos, anulaciones, tickets, tiers, events, qrPayments, null, null);

        var admin = user(1, "ROLE_ADMIN");
        var turno = new TurnoCaja();
        turno.setEstado("ABIERTO");

        var producto = new Producto();
        producto.setId(10);
        producto.setStockActual(0);
        producto.setDisponible(false);

        var detallePedido = new DetallePedido(producto, 1, new BigDecimal("25.00"), null);
        detallePedido.setEstadoPreparacion("ENTREGADO");
        var pedido = new Pedido();
        pedido.setId(50);
        pedido.addDetalle(detallePedido);

        var venta = new Venta();
        venta.setId(100);
        venta.setEstado("EMITIDA");
        venta.setTotalVenta(new BigDecimal("25.00"));
        venta.setPedido(pedido);
        venta.addDetalle(new DetalleVenta(producto, 1, new BigDecimal("25.00")));
        venta.addPago(new Pago(turno, "EFECTIVO", new BigDecimal("25.00"), new BigDecimal("25.00"), BigDecimal.ZERO, null));

        var event = new BarEvent();
        event.setCurrentAttendance(1);
        var tier = new TicketTier("General", new BigDecimal("25.00"), 50);
        tier.setSoldCount(1);
        event.addTier(tier);
        var usedTicket = new IssuedTicket();
        usedTicket.setStatus(IssuedTicketStatus.USED);
        usedTicket.setTier(tier);

        when(pedidoService.validarPinAdmin("1234", "admin")).thenReturn(admin);
        when(pedidoService.usuarioSolicitante("admin")).thenReturn(admin);
        when(ventas.findById(100)).thenReturn(Optional.of(venta));
        when(tickets.findByVentaId(100)).thenReturn(List.of(usedTicket));
        when(qrPayments.findByPedidoId(50)).thenReturn(Optional.empty());
        when(ventas.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var req = new AnularItemRequest();
        req.setPinAdmin("1234");
        req.setMotivo("Cortesía por demora");

        Venta voided = service.anularVenta(100, req, "admin");

        assertEquals("ANULADA", voided.getEstado());
        assertEquals(0, producto.getStockActual());
        assertFalse(producto.getDisponible());
        assertEquals("ENTREGADO", detallePedido.getEstadoPreparacion());
        assertEquals(IssuedTicketStatus.CANCELLED, usedTicket.getStatus());
        assertEquals(1, event.getCurrentAttendance());
        assertEquals(1, tier.getSoldCount());
    }

    @Test
    void yesterdayConsolidatedSummaryExcludesOpenShiftsFromTodayAndFuturePayments() {
        var registers = mock(CashRegisterRepository.class);
        var shifts = mock(TurnoCajaRepository.class);
        var pagos = mock(PagoRepository.class);
        var waiterShifts = mock(WaiterShiftRepository.class);
        var handovers = mock(WaiterHandoverRepository.class);

        var register = new CashRegister("CAJA-01", "Caja Principal", "Salón", false);
        register.setId(1);
        register.setActive(true);
        when(registers.findAllByOrderByCodeAsc()).thenReturn(List.of(register));

        java.time.LocalDate yesterday = java.time.LocalDate.now().minusDays(1);
        var yesterdayShift = new TurnoCaja();
        yesterdayShift.setId(10);
        yesterdayShift.setCashRegister(register);
        yesterdayShift.setUsuario(user(1, "ROLE_CAJERO"));
        yesterdayShift.setFechaApertura(yesterday.atTime(20, 0));
        yesterdayShift.setFondoInicial(new BigDecimal("100.00"));
        yesterdayShift.setEstado("ABIERTO");

        when(shifts.findForConsolidatedSummary(
                yesterday.atStartOfDay(),
                yesterday.plusDays(1).atStartOfDay(),
                false)).thenReturn(List.of(yesterdayShift));

        var yesterdaySale = new Venta();
        yesterdaySale.setId(101);
        yesterdaySale.setFechaHoraEmision(yesterday.atTime(22, 30));
        var yesterdayPayment = new Pago(yesterdayShift, "EFECTIVO", new BigDecimal("300.00"),
                new BigDecimal("300.00"), BigDecimal.ZERO, null);
        yesterdayPayment.setVenta(yesterdaySale);

        var todaySale = new Venta();
        todaySale.setId(102);
        todaySale.setFechaHoraEmision(java.time.LocalDate.now().atTime(0, 30));
        var todayPayment = new Pago(yesterdayShift, "EFECTIVO", new BigDecimal("80.00"),
                new BigDecimal("80.00"), BigDecimal.ZERO, null);
        todayPayment.setVenta(todaySale);

        when(pagos.findValidByShiftIds(List.of(10))).thenReturn(List.of(yesterdayPayment, todayPayment));
        when(waiterShifts.findByStatuses(any())).thenReturn(List.of());
        when(handovers.findReceivedBetween(any(), any(), any())).thenReturn(List.of());

        var service = new ConsolidatedSummaryService(registers, shifts, pagos, waiterShifts, handovers);
        var summary = service.build(yesterday, yesterday);

        assertEquals(0, new BigDecimal("300.00").compareTo(summary.grandTotal()));
        assertEquals(1, summary.salesCount());
        verify(shifts).findForConsolidatedSummary(yesterday.atStartOfDay(), yesterday.plusDays(1).atStartOfDay(), false);
    }

    @Test
    void shiftExpectedCashIncludesWaiterAdjustmentAndRespectsBlindCount() {
        var shift = new TurnoCaja();
        shift.setFondoInicial(new BigDecimal("100.00"));
        shift.setTotalEfectivoSistema(new BigDecimal("50.00"));
        shift.adjustWaiterCash(new BigDecimal("-30.00"));

        assertEquals(0, new BigDecimal("120.00").compareTo(shift.getEfectivoEsperado()));

        shift.setTotalEfectivoSistema(null);
        assertNull(shift.getEfectivoEsperado());
    }
}
