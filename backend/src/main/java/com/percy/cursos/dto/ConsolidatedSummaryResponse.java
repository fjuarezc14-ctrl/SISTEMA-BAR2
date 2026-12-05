package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Consolidado General Multicaja (solo Administrador): métricas por caja y por turno,
 * y gran total por método de pago (EFECTIVO, YAPE, PLIN, TARJETA) calculado desde los pagos reales.
 */
public record ConsolidatedSummaryResponse(
        LocalDate from,
        LocalDate to,
        LocalDateTime generatedAt,
        int openRegisters,
        int salesCount,
        Map<String, BigDecimal> totalsByMethod,
        BigDecimal grandTotal,
        BigDecimal totalCashDifference,
        List<RegisterSummary> registers,
        List<WaiterCash> waiterCashOnHand,
        List<ReceivedHandover> receivedHandovers) {

    public record WaiterCash(Integer shiftId, String waiterName, String status, BigDecimal cashOnHand) {}

    public record ReceivedHandover(Integer id, Integer waiterShiftId, String waiterName, String cashierName,
            String registerCode, LocalDateTime receivedAt, BigDecimal amount, BigDecimal difference) {}

    /** Resumen de una caja: estado actual y acumulado de sus turnos dentro del rango. */
    public record RegisterSummary(
            Integer registerId,
            String code,
            String name,
            boolean virtualChannel,
            boolean active,
            String status,
            String currentCashierName,
            LocalDateTime currentShiftOpenedAt,
            int shiftsCount,
            int salesCount,
            Map<String, BigDecimal> totalsByMethod,
            BigDecimal total,
            BigDecimal expectedCashInDrawer,
            BigDecimal cashDifference,
            List<ShiftSummary> shifts) {
    }

    /** Resumen de un turno: cajero, fondo, cobros por método y resultado del arqueo ciego. */
    public record ShiftSummary(
            Integer shiftId,
            String cashierName,
            String status,
            LocalDateTime openedAt,
            LocalDateTime closedAt,
            BigDecimal openingFloat,
            BigDecimal openingDifference,
            int salesCount,
            Map<String, BigDecimal> totalsByMethod,
            BigDecimal total,
            BigDecimal expectedCash,
            BigDecimal countedCash,
            BigDecimal difference) {
    }
}
