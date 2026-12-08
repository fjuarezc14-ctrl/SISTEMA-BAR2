package com.percy.cursos.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.ConsolidatedSummaryResponse;
import com.percy.cursos.dto.ConsolidatedSummaryResponse.RegisterSummary;
import com.percy.cursos.dto.ConsolidatedSummaryResponse.ShiftSummary;
import com.percy.cursos.dto.ConsolidatedSummaryResponse.ReceivedHandover;
import com.percy.cursos.dto.ConsolidatedSummaryResponse.WaiterCash;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.model.CashRegister;
import com.percy.cursos.model.Pago;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.CashRegisterRepository;
import com.percy.cursos.repository.PagoRepository;
import com.percy.cursos.repository.TurnoCajaRepository;
import com.percy.cursos.repository.WaiterHandoverRepository;
import com.percy.cursos.repository.WaiterShiftRepository;

/**
 * Consolidado General Multicaja para el Administrador.
 * Los montos se calculan desde los pagos reales de ventas no anuladas (no desde los acumulados del turno,
 * que agrupan Yape y Plin en una sola columna), garantizando el desglose exacto por método.
 */
@Service
@Transactional(readOnly = true)
public class ConsolidatedSummaryService {

    private static final long MAX_RANGE_DAYS = 92;

    private final CashRegisterRepository cashRegisterRepository;
    private final TurnoCajaRepository turnoCajaRepository;
    private final PagoRepository pagoRepository;
    private final WaiterShiftRepository waiterShifts;
    private final WaiterHandoverRepository handovers;

    public ConsolidatedSummaryService(
            CashRegisterRepository cashRegisterRepository,
            TurnoCajaRepository turnoCajaRepository,
            PagoRepository pagoRepository, WaiterShiftRepository waiterShifts,
            WaiterHandoverRepository handovers) {
        this.cashRegisterRepository = cashRegisterRepository;
        this.turnoCajaRepository = turnoCajaRepository;
        this.pagoRepository = pagoRepository;
        this.waiterShifts = waiterShifts;
        this.handovers = handovers;
    }

    /**
     * @param from fecha inicial (inclusive); por defecto hoy
     * @param to   fecha final (inclusive); por defecto igual a from
     */
    public ConsolidatedSummaryResponse build(LocalDate from, LocalDate to) {
        LocalDate start = from != null ? from : LocalDate.now();
        LocalDate end = to != null ? to : start;
        validateRange(start, end);

        LocalDateTime fromDt = start.atStartOfDay();
        LocalDateTime toDt = end.plusDays(1).atStartOfDay();
        boolean includeOpen = !end.isBefore(LocalDate.now());
        List<TurnoCaja> shifts = turnoCajaRepository.findForConsolidatedSummary(fromDt, toDt, includeOpen);
        Map<Integer, ShiftAggregate> aggregates = aggregatePayments(shifts, fromDt, toDt);

        List<RegisterSummary> registerSummaries = new ArrayList<>();
        PaymentTotals grandTotals = new PaymentTotals();
        BigDecimal totalDifference = BigDecimal.ZERO;
        int totalSales = 0;
        int openRegisters = 0;

        for (CashRegister register : cashRegisterRepository.findAllByOrderByCodeAsc()) {
            List<TurnoCaja> registerShifts = shifts.stream()
                    .filter(t -> t.getCashRegister() != null && register.getId().equals(t.getCashRegister().getId()))
                    .toList();
            // Las cajas inactivas sin movimiento no aportan información al consolidado
            if (!register.isActive() && registerShifts.isEmpty()) {
                continue;
            }
            RegisterSummary summary = summarizeRegister(register, registerShifts, aggregates);
            registerSummaries.add(summary);

            summary.totalsByMethod().forEach(grandTotals::add);
            totalDifference = totalDifference.add(summary.cashDifference());
            totalSales += summary.salesCount();
            if ("OPEN".equals(summary.status())) {
                openRegisters++;
            }
        }

        List<WaiterCash> cashOnHand = waiterShifts.findByStatuses(
                List.of(WaiterShift.Status.OPEN, WaiterShift.Status.PENDING_HANDOVER)).stream()
                .map(s -> new WaiterCash(s.getId(), s.getWaiter().getNombreCompleto(), s.getStatus().name(),
                        PaymentTotals.scale(s.getCountedCash() == null ? s.availableCash().add(s.getPaymentShift() == null
                                ? BigDecimal.ZERO : s.getPaymentShift().getTotalEfectivoSistema()) : s.getCountedCash())))
                .toList();
        List<ReceivedHandover> received = handovers.findReceivedBetween(
                        start.atStartOfDay(), end.plusDays(1).atStartOfDay(), null).stream()
                .map(h -> new ReceivedHandover(h.getId(), h.getWaiterShift().getId(),
                        h.getWaiterShift().getWaiter().getNombreCompleto(), h.getReceivedBy().getNombreCompleto(),
                        h.getCashierShift().getCashRegister() == null ? null : h.getCashierShift().getCashRegister().getCode(),
                        h.getCreatedAt(), PaymentTotals.scale(h.getCountedCash()), PaymentTotals.scale(h.getDifference())))
                .toList();
        return new ConsolidatedSummaryResponse(start, end, LocalDateTime.now(), openRegisters, totalSales,
                grandTotals.asMap(), grandTotals.total(), PaymentTotals.scale(totalDifference), registerSummaries,
                cashOnHand, received);
    }

    private void validateRange(LocalDate start, LocalDate end) {
        if (end.isBefore(start)) {
            throw new BadRequestException("La fecha final no puede ser anterior a la fecha inicial");
        }
        if (ChronoUnit.DAYS.between(start, end) > MAX_RANGE_DAYS) {
            throw new BadRequestException("El rango máximo del consolidado es de " + MAX_RANGE_DAYS + " días");
        }
    }

    // Agrupa los pagos válidos por turno dentro de la ventana temporal consultada
    private Map<Integer, ShiftAggregate> aggregatePayments(List<TurnoCaja> shifts, LocalDateTime fromDt, LocalDateTime toDt) {
        Map<Integer, ShiftAggregate> result = new HashMap<>();
        shifts.forEach(t -> result.put(t.getId(), new ShiftAggregate()));
        if (shifts.isEmpty()) {
            return result;
        }
        List<Integer> ids = shifts.stream().map(TurnoCaja::getId).toList();
        for (Pago pago : pagoRepository.findValidByShiftIds(ids)) {
            LocalDateTime emittedAt = pago.getVenta() != null ? pago.getVenta().getFechaHoraEmision() : null;
            if (emittedAt != null && (emittedAt.isBefore(fromDt) || !emittedAt.isBefore(toDt))) {
                continue;
            }
            ShiftAggregate agg = result.get(pago.getTurnoCaja().getId());
            agg.totals.add(pago.getMetodoPago(), pago.getMontoPagado());
            agg.saleIds.add(pago.getVenta().getId());
        }
        return result;
    }

    private RegisterSummary summarizeRegister(CashRegister register, List<TurnoCaja> shifts, Map<Integer, ShiftAggregate> aggregates) {
        PaymentTotals registerTotals = new PaymentTotals();
        BigDecimal difference = BigDecimal.ZERO;
        BigDecimal expectedInDrawer = BigDecimal.ZERO;
        int sales = 0;
        TurnoCaja openShift = null;
        List<ShiftSummary> shiftSummaries = new ArrayList<>();

        for (TurnoCaja shift : shifts.stream().sorted(Comparator.comparing(TurnoCaja::getFechaApertura).reversed()).toList()) {
            ShiftAggregate agg = aggregates.getOrDefault(shift.getId(), new ShiftAggregate());
            ShiftSummary s = summarizeShift(shift, agg);
            shiftSummaries.add(s);
            registerTotals.addAll(agg.totals);
            sales += s.salesCount();
            if (shift.isOpen()) {
                openShift = shift;
                expectedInDrawer = expectedInDrawer.add(s.expectedCash());
            } else if (shift.getDiferencia() != null) {
                difference = difference.add(shift.getDiferencia());
            }
        }

        String status = openShift != null ? "OPEN" : (shifts.isEmpty() ? "IDLE" : "CLOSED");
        return new RegisterSummary(
                register.getId(), register.getCode(), register.getName(), register.isVirtualChannel(), register.isActive(),
                status,
                openShift != null ? openShift.getUsuario().getNombreCompleto() : null,
                openShift != null ? openShift.getFechaApertura() : null,
                shifts.size(), sales, registerTotals.asMap(), registerTotals.total(),
                PaymentTotals.scale(expectedInDrawer), PaymentTotals.scale(difference), shiftSummaries);
    }

    private ShiftSummary summarizeShift(TurnoCaja shift, ShiftAggregate agg) {
        BigDecimal openingFloat = PaymentTotals.scale(shift.getFondoInicial());
        BigDecimal expectedCash = PaymentTotals.scale(openingFloat.add(agg.totals.get("EFECTIVO"))
                .add(shift.getWaiterCashAdjustment()));
        return new ShiftSummary(
                shift.getId(),
                shift.getUsuario().getNombreCompleto(),
                shift.isOpen() ? "OPEN" : "CLOSED",
                shift.getFechaApertura(),
                shift.getFechaCierre(),
                openingFloat,
                shift.getOpeningDifference(),
                agg.saleIds.size(),
                agg.totals.asMap(),
                agg.totals.total(),
                expectedCash,
                shift.getConteoEfectivoCiego() != null ? PaymentTotals.scale(shift.getConteoEfectivoCiego()) : null,
                shift.getDiferencia() != null ? PaymentTotals.scale(shift.getDiferencia()) : null);
    }

    // Acumulado interno por turno: montos por método y ventas distintas
    private static final class ShiftAggregate {
        private final PaymentTotals totals = new PaymentTotals();
        private final Set<Integer> saleIds = new HashSet<>();
    }
}
