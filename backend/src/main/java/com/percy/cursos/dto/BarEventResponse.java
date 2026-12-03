package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Resumen de evento, aforo en vivo y tarifas disponibles.
 */
public record BarEventResponse(
        Integer id,
        String name,
        String description,
        LocalDate eventDate,
        LocalTime startTime,
        LocalTime endTime,
        Integer maxCapacity,
        Integer currentAttendance,
        String status,
        List<TierView> tiers) {

    public record TierView(
            Integer id,
            String name,
            BigDecimal price,
            Integer totalQuota,
            Integer soldCount,
            Integer availableQuota,
            boolean active) {}
}
