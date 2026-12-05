package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Caja con su disponibilidad actual: si está ocupada, quién la opera y desde cuándo.
 * No incluye montos (el arqueo ciego se mantiene para el cajero).
 */
public record CashRegisterResponse(
        Integer id,
        String code,
        String name,
        String location,
        boolean virtualChannel,
        boolean active,
        boolean systemRegister,
        LocalDateTime createdAt,
        boolean occupied,
        Integer currentShiftId,
        String currentCashierName,
        LocalDateTime currentShiftOpenedAt,
        BigDecimal suggestedOpeningFloat,
        BigDecimal openingTolerance) {
}
