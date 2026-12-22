package com.percy.cursos.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.ReportData;
import com.percy.cursos.dto.ReportData.Column;
import com.percy.cursos.dto.ReportData.Format;
import com.percy.cursos.dto.ReportData.Metric;
import com.percy.cursos.dto.ReportData.Section;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.BarEvent;
import com.percy.cursos.model.CashRegister;
import com.percy.cursos.model.DetalleVenta;
import com.percy.cursos.model.IssuedTicket;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.ReservationGuest;
import com.percy.cursos.model.ReservationStatus;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.Venta;
import com.percy.cursos.model.WaiterHandover;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.CashRegisterRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.PagoRepository;
import com.percy.cursos.model.Pago;
import com.percy.cursos.repository.ReportQueries;
import com.percy.cursos.repository.WaiterHandoverRepository;
import com.percy.cursos.repository.WaiterShiftRepository;

@Service
@Transactional(readOnly = true)
public class ReportService {
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final List<String> PAYMENT_METHODS = List.of("EFECTIVO", "YAPE", "PLIN", "TARJETA");

    private final ReportQueries queries;
    private final CashRegisterRepository registers;
    private final ProductoRepository products;
    private final WaiterShiftRepository waiterShifts;
    private final WaiterHandoverRepository handovers;
    private final PagoRepository payments;

    public ReportService(ReportQueries queries, CashRegisterRepository registers, ProductoRepository products,
            WaiterShiftRepository waiterShifts, WaiterHandoverRepository handovers, PagoRepository payments) {
        this.payments = payments;
        this.waiterShifts = waiterShifts;
        this.handovers = handovers;
        this.queries = queries;
        this.registers = registers;
        this.products = products;
    }

    public ReportData generate(ReportType type, ReportPeriod period, Integer registerId) {
        String register = registerId == null ? "Todas las cajas"
                : registers.findById(registerId).map(r -> r.getCode() + " · " + r.getName())
                        .orElseThrow(() -> new ResourceNotFoundException("Caja no encontrada"));
        Content content = switch (type) {
            case CASH -> cash(period, registerId);
            case WAITER_CASH -> waiterCash(period, registerId);
            case SALES -> sales(period, registerId);
            case STAFF -> staff(period, registerId);
            case ADMISSIONS -> admissions(period, registerId);
            case INVENTORY -> inventory(period, registerId);
        };
        return new ReportData(type.title(), period.from(), period.to(), register, LocalDateTime.now(),
                content.notes(), content.metrics(), content.sections());
    }

    private Content cash(ReportPeriod period, Integer registerId) {
        List<Venta> sales = queries.sales(period.from(), period.to(), registerId);
        List<TurnoCaja> shifts = queries.shifts(period.from(), period.to(), registerId);
        Map<String, RegisterCashTotals> byRegister = new TreeMap<>();
        Map<String, Map<String, BigDecimal>> byChannel = new LinkedHashMap<>();
        Map<Integer, ShiftSalesTotals> byShift = new HashMap<>();
        for (String channel : List.of("SALON", "QR_TABLE", "QUICK_SALE", "DOOR")) {
            byChannel.put(channel, new HashMap<>());
        }
        for (Venta sale : sales) {
            CashRegister reg = sale.getCashRegister();
            String code = registerCode(reg);
            String name = reg != null ? reg.getName() : "Sin caja asignada";
            boolean virtual = reg != null && reg.isVirtualChannel();
            RegisterCashTotals registerTotals = byRegister.computeIfAbsent(code, key -> new RegisterCashTotals(code, name, virtual));
            registerTotals.salesCount++;
            if (sale.getTurnoCaja() != null) {
                ShiftSalesTotals shiftTotals = byShift.computeIfAbsent(sale.getTurnoCaja().getId(), k -> new ShiftSalesTotals());
                shiftTotals.salesCount++;
                shiftTotals.revenue = shiftTotals.revenue.add(sale.getTotalVenta() != null ? sale.getTotalVenta() : ZERO);
            }
            Map<String, BigDecimal> channelTotals = byChannel.get(channel(sale));
            sale.getPagos().forEach(payment -> {
                registerTotals.payments.merge(payment.getMetodoPago(), payment.getMontoPagado(), BigDecimal::add);
                channelTotals.merge(payment.getMetodoPago(), payment.getMontoPagado(), BigDecimal::add);
            });
        }
        for (TurnoCaja shift : shifts) {
            CashRegister reg = shift.getCashRegister();
            String code = registerCode(reg);
            String name = reg != null ? reg.getName() : "Sin caja asignada";
            boolean virtual = reg != null && reg.isVirtualChannel();
            RegisterCashTotals registerTotals = byRegister.computeIfAbsent(code, key -> new RegisterCashTotals(code, name, virtual));
            registerTotals.shiftsCount++;
            if (inside(shift.getFechaCierre(), period) && shift.getDiferencia() != null) {
                registerTotals.difference = registerTotals.difference.add(shift.getDiferencia());
            }
        }
        List<RegisterCashTotals> activeRegisters = byRegister.values().stream()
                .filter(r -> !r.virtual || r.salesCount > 0)
                .toList();

        List<Column> registerCols = new ArrayList<>();
        registerCols.add(text("Caja"));
        registerCols.add(text("Nombre"));
        registerCols.add(number("Turnos"));
        registerCols.add(number("Ventas"));
        PAYMENT_METHODS.forEach(method -> registerCols.add(money(method)));
        registerCols.add(money("Otros"));
        registerCols.add(money("Total"));
        registerCols.add(money("Diferencia de arqueos"));

        int totalShifts = 0;
        int totalSales = 0;
        Map<String, BigDecimal> grandPayments = new HashMap<>();
        BigDecimal grandOther = ZERO;
        BigDecimal grandTotal = ZERO;
        BigDecimal grandDiff = ZERO;
        List<List<Object>> registerRows = new ArrayList<>();
        for (RegisterCashTotals r : activeRegisters) {
            List<Object> values = new ArrayList<>();
            values.add(r.code);
            values.add(r.name);
            values.add(r.shiftsCount);
            values.add(r.salesCount);
            BigDecimal known = ZERO;
            for (String method : PAYMENT_METHODS) {
                BigDecimal amount = r.payments.getOrDefault(method, ZERO);
                values.add(amount);
                known = known.add(amount);
                grandPayments.merge(method, amount, BigDecimal::add);
            }
            BigDecimal total = r.payments.values().stream().reduce(ZERO, BigDecimal::add);
            BigDecimal other = total.subtract(known);
            values.add(other);
            values.add(total);
            values.add(r.difference);
            registerRows.add(values);

            totalShifts += r.shiftsCount;
            totalSales += r.salesCount;
            grandOther = grandOther.add(other);
            grandTotal = grandTotal.add(total);
            grandDiff = grandDiff.add(r.difference);
        }
        if (!activeRegisters.isEmpty()) {
            List<Object> totalRow = new ArrayList<>();
            totalRow.add("TOTAL GENERAL");
            totalRow.add("");
            totalRow.add(totalShifts);
            totalRow.add(totalSales);
            for (String method : PAYMENT_METHODS) {
                totalRow.add(grandPayments.getOrDefault(method, ZERO));
            }
            totalRow.add(grandOther);
            totalRow.add(grandTotal);
            totalRow.add(grandDiff);
            registerRows.add(totalRow);
        }

        List<List<Object>> shiftRows = shifts.stream()
                .sorted(Comparator.comparing(TurnoCaja::getFechaApertura).reversed())
                .map(shift -> {
                    ShiftSalesTotals st = byShift.getOrDefault(shift.getId(), new ShiftSalesTotals());
                    return row(shift.getId(), registerCode(shift.getCashRegister()), shift.getUsuario().getNombreCompleto(),
                            time(shift.getFechaApertura()), time(shift.getFechaCierre()), shift.getEstado(),
                            st.salesCount, st.revenue,
                            shift.getFondoInicial(), shift.getOpeningDifference(), shift.getConteoEfectivoCiego(), shift.getDiferencia());
                })
                .toList();
        BigDecimal difference = sum(shifts, shift -> inside(shift.getFechaCierre(), period) ? shift.getDiferencia() : ZERO);
        return new Content(List.of("La recaudación usa la fecha de emisión. Cada arqueo corresponde al turno completo."),
                List.of(metric("Recaudación", Format.MONEY, sum(sales, Venta::getTotalVenta)),
                        metric("Ventas emitidas", Format.NUMBER, sales.size()),
                        metric("Diferencia de cierres del periodo", Format.MONEY, difference)),
                List.of(new Section("Recaudación por caja", registerCols, registerRows),
                        paymentSection("Recaudación por canal", "Canal", byChannel),
                        section("Turnos y arqueos", shiftRows, number("Turno"), text("Caja"), text("Cajero"),
                                text("Apertura"), text("Cierre"), text("Estado"), number("Ventas"), money("Total vendido"),
                                money("Fondo"), money("Diferencia de apertura"), money("Contado"), money("Diferencia"))));
    }

    private static final class RegisterCashTotals {
        private final String code;
        private final String name;
        private final boolean virtual;
        private int shiftsCount;
        private int salesCount;
        private BigDecimal difference = ZERO;
        private final Map<String, BigDecimal> payments = new HashMap<>();

        private RegisterCashTotals(String code, String name, boolean virtual) {
            this.code = code;
            this.name = name;
            this.virtual = virtual;
        }
    }

    private static final class ShiftSalesTotals {
        private int salesCount;
        private BigDecimal revenue = ZERO;
    }

    private Content waiterCash(ReportPeriod period, Integer registerId) {
        List<WaiterHandover> received = handovers.findReceivedBetween(period.from(), period.to(), registerId);
        Map<Integer, WaiterShift> included = new LinkedHashMap<>();
        waiterShifts.findOpenedBetween(period.from(), period.to()).stream()
                .filter(shift -> registerId == null || (shift.getPaymentShift() != null
                        && registerId.equals(shift.getPaymentShift().getCashRegister().getId())))
                .forEach(shift -> included.put(shift.getId(), shift));
        Map<Integer, BigDecimal> receivedByShift = new HashMap<>();
        for (WaiterHandover handover : received) {
            WaiterShift shift = handover.getWaiterShift();
            included.putIfAbsent(shift.getId(), shift);
            receivedByShift.put(shift.getId(), handover.getCountedCash());
        }

        var ledgerIds = included.values().stream().map(WaiterShift::getPaymentShift)
                .filter(java.util.Objects::nonNull).map(TurnoCaja::getId).toList();
        Map<Integer, List<Pago>> personalCash = new HashMap<>();
        if (!ledgerIds.isEmpty()) {
            for (Pago payment : payments.findValidByShiftIds(ledgerIds)) {
                if ("EFECTIVO".equals(payment.getMetodoPago())) {
                    personalCash.computeIfAbsent(payment.getTurnoCaja().getId(), key -> new ArrayList<>()).add(payment);
                }
            }
        }
        Map<Integer, WaiterCashTotals> byWaiter = new LinkedHashMap<>();
        for (WaiterShift shift : included.values()) {
            Usuario waiter = shift.getWaiter();
            byWaiter.computeIfAbsent(waiter.getId(), key -> new WaiterCashTotals(waiter.getNombreCompleto()))
                    .add(shift, receivedByShift.getOrDefault(shift.getId(), ZERO), shift.getPaymentShift() == null
                            ? List.of() : personalCash.getOrDefault(shift.getPaymentShift().getId(), List.of()));
        }
        List<List<Object>> rows = byWaiter.values().stream()
                .sorted(Comparator.comparing((WaiterCashTotals totals) -> totals.name))
                .map(t -> row(t.name, t.shifts, t.openingFloat, t.collected, t.change, t.received, t.difference))
                .toList();
        return new Content(List.of(
                "Incluye turnos iniciados o rendiciones recibidas en el periodo. Al filtrar por caja, se incluyen rendiciones recibidas y turnos personales registrados allí.",
                "Fondo, cobrado, vuelto y diferencia corresponden al turno completo. Rendido muestra el efectivo recibido en caja dentro del periodo."),
                List.of(metric("Efectivo rendido", Format.MONEY, sum(received, WaiterHandover::getCountedCash)),
                        metric("Rendiciones recibidas", Format.NUMBER, received.size()),
                        metric("Mozos", Format.NUMBER, byWaiter.size())),
                List.of(section("Efectivo por mozo", rows, text("Mozo"), number("Turnos"), money("Fondo"),
                        money("Cobrado bruto"), money("Vuelto"), money("Rendido"), money("Diferencia de arqueo"))));
    }

    private static final class WaiterCashTotals {
        private final String name;
        private int shifts;
        private BigDecimal openingFloat = ZERO;
        private BigDecimal collected = ZERO;
        private BigDecimal change = ZERO;
        private BigDecimal received = ZERO;
        private BigDecimal difference = ZERO;

        private WaiterCashTotals(String name) {
            this.name = name;
        }

        private void add(WaiterShift shift, BigDecimal receivedCash, List<Pago> cashPayments) {
            shifts++;
            openingFloat = openingFloat.add(shift.getOpeningFloat());
            if (shift.getStatus() != WaiterShift.Status.CLOSED) {
                collected = collected.add(shift.getCashCollectedTotal());
                change = change.add(shift.getChangeGivenTotal());
            }
            collected = collected.add(sum(cashPayments, Pago::getMontoRecibido));
            change = change.add(sum(cashPayments, Pago::getVueltoEntregado));
            received = received.add(receivedCash);
            if (shift.getDifference() != null) {
                difference = difference.add(shift.getDifference());
            }
        }
    }

    private Content sales(ReportPeriod period, Integer registerId) {
        List<Object[]> headers = queries.saleHeaders(period.from(), period.to(), registerId);
        List<Object[]> details = queries.saleDetailRows(period.from(), period.to(), registerId);
        Map<Integer, Ranking> productRank = new HashMap<>();
        Map<Integer, Ranking> categoryRank = new HashMap<>();
        Map<Integer, Ranking> hourly = new TreeMap<>();
        BigDecimal totalSales = ZERO;
        for (Object[] row : headers) {
            LocalDateTime issuedAt = (LocalDateTime) row[0];
            BigDecimal amount = (BigDecimal) row[1];
            totalSales = totalSales.add(amount);
            int hour = issuedAt.getHour();
            Ranking hourTotal = hourly.computeIfAbsent(hour, key -> new Ranking("%02d:00".formatted(key)));
            hourTotal.quantity++;
            hourTotal.revenue = hourTotal.revenue.add(amount);
        }
        for (Object[] row : details) {
            Integer prodId = (Integer) row[0];
            String prodName = (String) row[1];
            Integer catId = (Integer) row[2];
            String catName = (String) row[3];
            int qty = (Integer) row[4];
            BigDecimal subtotal = (BigDecimal) row[5];
            BigDecimal unitCost = (BigDecimal) row[6];
            BigDecimal refCost = (BigDecimal) row[7];
            BigDecimal effectiveCost = unitCost != null ? unitCost : refCost;
            BigDecimal profit = effectiveCost == null ? ZERO
                    : subtotal.subtract(effectiveCost.multiply(BigDecimal.valueOf(qty)));
            Ranking pRank = productRank.computeIfAbsent(prodId, key -> new Ranking(prodName));
            pRank.quantity += qty;
            pRank.revenue = pRank.revenue.add(subtotal);
            pRank.profit = pRank.profit.add(profit);
            Ranking cRank = categoryRank.computeIfAbsent(catId,
                    key -> new Ranking(catName == null ? "Sin categoría" : catName));
            cRank.quantity += qty;
            cRank.revenue = cRank.revenue.add(subtotal);
            cRank.profit = cRank.profit.add(profit);
        }
        return new Content(List.of("La utilidad usa el costo registrado al momento de vender (o el costo referencial actual en ventas antiguas). Se omiten los ítems sin costo.",
                        "El ranking incluye productos de carta. Las entradas también se cuentan en el total y en las ventas por hora."),
                List.of(metric("Ventas", Format.MONEY, totalSales),
                        metric("Comprobantes", Format.NUMBER, headers.size()),
                        metric("Utilidad bruta estimada", Format.MONEY, sum(new ArrayList<>(productRank.values()), rank -> rank.profit))),
                List.of(rankingSection("Productos", "Producto", productRank), rankingSection("Categorías", "Categoría", categoryRank),
                        section("Ventas por hora", hourly.values().stream().map(rank -> row(rank.name, rank.quantity, rank.revenue)).toList(),
                                text("Hora"), number("Comprobantes"), money("Ventas"))));
    }

    private Content staff(ReportPeriod period, Integer registerId) {
        List<Venta> sales = queries.sales(period.from(), period.to(), registerId);
        Set<Integer> soldOrders = new HashSet<>();
        Set<Integer> soldSessions = new HashSet<>();
        Map<Integer, StaffTotals> waiters = new HashMap<>();
        Map<Integer, StaffTotals> cashiers = new HashMap<>();
        for (Venta sale : sales) {
            if (sale.getUsuario() != null) {
                staffTotals(cashiers, sale.getUsuario()).addSale(sale.getTotalVenta());
            }
            Pedido order = sale.getPedido();
            if (order == null) continue;
            soldOrders.add(order.getId());
            if (order.getTableSession() != null) soldSessions.add(order.getTableSession().getId());
            if (order.getMesa() != null && isWaiter(order.getUsuario())) {
                staffTotals(waiters, order.getUsuario()).addSale(sale.getTotalVenta());
            }
        }
        for (Pedido order : queries.tableOrders(period.from(), period.to())) {
            if (!isWaiter(order.getUsuario()) || (registerId != null && !soldOrders.contains(order.getId()))) continue;
            StaffTotals totals = staffTotals(waiters, order.getUsuario());
            totals.tables.add(order.getMesa().getId());
            if ("QR_TABLE".equals(order.getOrderSource()) && order.getTableSession() != null
                    && order.getTableSession().getAssignedWaiter() != null) totals.qrOrders++;
        }
        for (var session : queries.claimedSessions(period.from(), period.to())) {
            if (!isWaiter(session.getAssignedWaiter()) || (registerId != null && !soldSessions.contains(session.getId()))) continue;
            StaffTotals totals = staffTotals(waiters, session.getAssignedWaiter());
            totals.tables.add(session.getMesa().getId());
            totals.claims++;
            totals.claimSeconds += Math.max(0, Duration.between(session.getOpenedAt(), session.getClaimedAt()).getSeconds());
        }
        return new Content(List.of("Mesas atendidas cuenta mesas físicas distintas por mozo. Los reclamos se atribuyen al mozo registrado en la sesión.",
                        "Con una caja seleccionada, la atención se limita a pedidos o sesiones con ventas en esa caja durante el periodo."),
                List.of(metric("Mozos con actividad", Format.NUMBER, waiters.size()),
                        metric("Operadores de caja con ventas", Format.NUMBER, cashiers.size()),
                        metric("Órdenes QR asignadas", Format.NUMBER, waiters.values().stream().mapToInt(value -> value.qrOrders).sum())),
                List.of(section("Mozos", staffRows(waiters).stream().map(t -> row(t.name, t.tables.size(), t.qrOrders, t.claims,
                                t.claims == 0 ? null : ratio(t.claimSeconds, t.claims * 60L), t.sales, t.revenue)).toList(),
                                text("Mozo"), number("Mesas"), number("Órdenes QR"), number("Reclamos"),
                                new Column("Minutos por reclamo", Format.DECIMAL), number("Ventas"), money("Total vendido")),
                        section("Operadores de caja", staffRows(cashiers).stream().map(t -> row(t.name, t.sales, t.revenue)).toList(),
                                text("Operador"), number("Ventas"), money("Total vendido"))));
    }

    private Content admissions(ReportPeriod period, Integer registerId) {
        List<Reservation> reservations = queries.reservations(period.from(), period.to());
        List<IssuedTicket> tickets = queries.tickets(period.from(), period.to(), registerId);
        Map<ReservationStatus, Integer> reservationsByStatus = new LinkedHashMap<>();
        for (ReservationStatus status : ReservationStatus.values()) reservationsByStatus.put(status, 0);
        long guests = 0;
        for (Reservation reservation : reservations) {
            reservationsByStatus.merge(reservation.getStatus(), 1, Integer::sum);
            guests += reservation.getGuests().stream().filter(ReservationGuest::isCheckedIn).count();
        }
        Map<String, Ranking> tiers = new TreeMap<>();
        for (IssuedTicket ticket : tickets) {
            String key = ticket.getTier().getEvent().getName() + " · " + ticket.getTier().getName();
            Ranking tally = tiers.computeIfAbsent(key, Ranking::new);
            tally.quantity++;
            if (ticket.getVenta() != null && "EMITIDA".equals(ticket.getVenta().getEstado())) {
                tally.revenue = tally.revenue.add(ticket.getTier().getPrice());
            }
        }
        int attended = reservationsByStatus.get(ReservationStatus.PARTIAL_CHECKIN)
                + reservationsByStatus.get(ReservationStatus.COMPLETED_CHECKIN);
        int noShows = reservationsByStatus.get(ReservationStatus.NO_SHOW);
        List<BarEvent> events = queries.events(period.from().toLocalDate(), period.lastDate());
        return new Content(List.of("Las reservas y el aforo corresponden al local. La caja filtra las entradas cuya venta está vinculada a esa caja.",
                        "La asistencia se calcula sobre reservas con asistencia o marcadas como NO_SHOW. El pico es el máximo registrado por el contador acumulado de ingresos."),
                List.of(metric("Reservas", Format.NUMBER, reservations.size()),
                        metric("Asistencia", Format.PERCENT, percentage(attended, attended + noShows)),
                        metric("No asistieron", Format.PERCENT, percentage(noShows, attended + noShows)),
                        metric("Invitados ingresados", Format.NUMBER, guests),
                        metric("Recaudación de entradas", Format.MONEY, sum(new ArrayList<>(tiers.values()), rank -> rank.revenue))),
                List.of(section("Reservas por estado", reservationsByStatus.entrySet().stream()
                                .map(entry -> row(reservationStatusLabel(entry.getKey()), entry.getValue())).toList(), text("Estado"), number("Reservas")),
                        section("Entradas por evento y tarifa", tiers.values().stream().map(tier -> row(tier.name, tier.quantity, tier.revenue)).toList(),
                                text("Evento y tarifa"), number("Entradas"), money("Recaudación")),
                        section("Aforo por evento", events.stream().map(event -> row(event.getName(), event.getEventDate().toString(),
                                        event.getMaxCapacity(), event.getCurrentAttendance())).toList(),
                                text("Evento"), text("Fecha"), number("Capacidad"), number("Pico registrado"))));
    }

    private Content inventory(ReportPeriod period, Integer registerId) {
        var stock = products.findAll().stream().sorted(Comparator.comparing(Producto::getNombre)).toList();
        var purchases = queries.purchases(period.from(), period.to());
        var losses = queries.losses(period.from(), period.to());
        var cancellations = queries.cancellations(period.from(), period.to(), registerId);
        var lowStock = stock.stream().filter(product -> product.getStockActual() != null && product.getStockMinimo() != null
                && product.getStockActual() <= product.getStockMinimo()).toList();
        return new Content(List.of("El stock es una foto actual valorizada al costo referencial. Compras, mermas y stock corresponden al local.",
                        "La caja filtra las anulaciones que pueden vincularse a una venta de esa caja."),
                List.of(metric("Stock valorizado", Format.MONEY, sum(stock, this::stockValue)),
                        metric("Productos bajo mínimo", Format.NUMBER, lowStock.size()),
                        metric("Compras del periodo", Format.MONEY, sum(purchases, purchase -> purchase.getTotalCompra())),
                        metric("Unidades de merma", Format.NUMBER, losses.stream().mapToInt(loss -> loss.getCantidad()).sum())),
                List.of(section("Stock actual y mínimo", stock.stream().map(p -> row(p.getNombre(), p.getStockActual(), p.getStockMinimo(),
                                        p.getCostoReferencial() == null ? null : stockValue(p), lowStock.contains(p) ? "Bajo mínimo" : "—")).toList(),
                                text("Producto"), number("Stock"), number("Mínimo"), money("Valor"), text("Alerta")),
                        section("Compras", purchases.stream().sorted(Comparator.comparing(p -> p.getFechaCompra())).map(p -> row(time(p.getFechaCompra()),
                                        p.getProveedor().getRazonSocial(), p.getNumeroFactura(), p.getTotalCompra())).toList(),
                                text("Fecha"), text("Proveedor"), text("Documento"), money("Total")),
                        section("Mermas", losses.stream().sorted(Comparator.comparing(m -> m.getFechaHora())).map(m -> row(time(m.getFechaHora()),
                                        m.getProducto().getNombre(), m.getCantidad(), m.getMotivo())).toList(),
                                text("Fecha"), text("Producto"), number("Cantidad"), text("Motivo")),
                        section("Anulaciones", cancellations.stream().sorted(Comparator.comparing(a -> a.getFechaHora())).map(a -> row(time(a.getFechaHora()),
                                        a.getTipo(), a.getComprobante(), a.getMontoAnulado(), a.getMotivo())).toList(),
                                text("Fecha"), text("Tipo"), text("Comprobante"), money("Monto"), text("Motivo"))));
    }

    private Section paymentSection(String title, String firstColumn, Map<String, Map<String, BigDecimal>> groups) {
        List<Column> columns = new ArrayList<>();
        columns.add(text(firstColumn));
        PAYMENT_METHODS.forEach(method -> columns.add(money(method)));
        columns.add(money("Otros"));
        columns.add(money("Total"));
        List<List<Object>> rows = new ArrayList<>();
        groups.forEach((name, amounts) -> {
            var values = new ArrayList<Object>();
            values.add(name);
            PAYMENT_METHODS.forEach(method -> values.add(amounts.getOrDefault(method, ZERO)));
            BigDecimal known = PAYMENT_METHODS.stream().map(method -> amounts.getOrDefault(method, ZERO)).reduce(ZERO, BigDecimal::add);
            BigDecimal total = amounts.values().stream().reduce(ZERO, BigDecimal::add);
            values.add(total.subtract(known));
            values.add(total);
            rows.add(values);
        });
        return new Section(title, columns, rows);
    }

    private Section rankingSection(String title, String label, Map<Integer, Ranking> ranking) {
        return section(title, ranking.values().stream().sorted(Comparator.comparingLong((Ranking r) -> r.quantity)
                        .reversed().thenComparing(r -> r.name))
                        .map(r -> row(r.name, r.quantity, r.revenue, r.profit, r.unitsWithoutCost)).toList(),
                text(label), number("Unidades"), money("Ventas"), money("Utilidad estimada"), number("Unidades sin costo"));
    }

    private static StaffTotals staffTotals(Map<Integer, StaffTotals> staff, Usuario user) {
        return staff.computeIfAbsent(user.getId(), key -> new StaffTotals(user.getNombreCompleto()));
    }

    private static List<StaffTotals> staffRows(Map<Integer, StaffTotals> totals) {
        return totals.values().stream().sorted(Comparator.comparing((StaffTotals row) -> row.revenue).reversed()
                .thenComparing(row -> row.name)).toList();
    }

    private static boolean isWaiter(Usuario user) {
        return user != null && "ROLE_MESERO".equals(user.getRol());
    }

    private static String channel(Venta sale) {
        Pedido order = sale.getPedido();
        if (order == null) return "DOOR";
        if ("QR_TABLE".equals(order.getOrderSource())) return "QR_TABLE";
        return "VENTA_RAPIDA".equals(order.getTipoPedido()) ? "QUICK_SALE" : "SALON";
    }

    private static String reservationStatusLabel(ReservationStatus status) {
        return switch (status) {
            case PENDING_PAYMENT -> "Pago pendiente";
            case EXPIRED -> "Pago vencido";
            case PENDING_APPROVAL -> "Por aprobar";
            case CONFIRMED -> "Confirmada";
            case PARTIAL_CHECKIN -> "Ingreso parcial";
            case COMPLETED_CHECKIN -> "Ingreso completo";
            case CANCELLED -> "Cancelada";
            case NO_SHOW -> "No asistió";
        };
    }

    private static String registerCode(CashRegister register) {
        return register == null ? "Sin caja asignada" : register.getCode();
    }

    private BigDecimal stockValue(Producto product) {
        if (product.isPreparadoPorReceta() || product.getCostoReferencial() == null || product.getStockActual() == null) return ZERO;
        return product.getCostoReferencial().multiply(BigDecimal.valueOf(product.getStockActual()));
    }

    private static <T> BigDecimal sum(List<T> values, Function<T, BigDecimal> amount) {
        return values.stream().map(amount).filter(java.util.Objects::nonNull).reduce(ZERO, BigDecimal::add);
    }

    private static BigDecimal percentage(long count, long total) {
        return total == 0 ? null : ratio(count * 100, total);
    }

    private static BigDecimal ratio(long count, long total) {
        return BigDecimal.valueOf(count).divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    private static boolean inside(LocalDateTime date, ReportPeriod period) {
        return date != null && !date.isBefore(period.from()) && date.isBefore(period.to());
    }

    private static String time(LocalDateTime date) {
        return date == null ? null : DATE_TIME.format(date);
    }

    private static Section section(String title, List<List<Object>> rows, Column... columns) {
        return new Section(title, List.of(columns), rows);
    }

    private static List<Object> row(Object... cells) { return java.util.Arrays.asList(cells); }
    private static Column text(String label) { return new Column(label, Format.TEXT); }
    private static Column number(String label) { return new Column(label, Format.NUMBER); }
    private static Column money(String label) { return new Column(label, Format.MONEY); }
    private static Metric metric(String label, Format format, Object value) { return new Metric(new Column(label, format), value); }

    private record Content(List<String> notes, List<Metric> metrics, List<Section> sections) {}

    private static final class Ranking {
        private final String name;
        private long quantity;
        private long unitsWithoutCost;
        private BigDecimal revenue = ZERO;
        private BigDecimal profit = ZERO;

        private Ranking(String name) { this.name = name; }

        private void add(DetalleVenta detail) {
            quantity += detail.getCantidad();
            revenue = revenue.add(detail.getSubtotal());
            BigDecimal cost = detail.getCostoUnitario() != null
                    ? detail.getCostoUnitario()
                    : detail.getProducto().getCostoReferencial();
            if (cost == null) {
                unitsWithoutCost += detail.getCantidad();
            } else {
                profit = profit.add(detail.getSubtotal().subtract(cost.multiply(BigDecimal.valueOf(detail.getCantidad()))));
            }
        }
    }

    private static final class StaffTotals {
        private final String name;
        private final Set<Integer> tables = new HashSet<>();
        private int qrOrders;
        private int claims;
        private long claimSeconds;
        private int sales;
        private BigDecimal revenue = ZERO;

        private StaffTotals(String name) { this.name = name; }

        private void addSale(BigDecimal amount) {
            sales++;
            revenue = revenue.add(amount);
        }
    }
}
