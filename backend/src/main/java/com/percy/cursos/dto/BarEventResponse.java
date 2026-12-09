package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Resumen de evento, aforo en vivo, tarifas disponibles y personalización visual de la landing.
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
        List<TierView> tiers,
        String themeBadge,
        String themeSubtitle,
        String themeAccentColor,
        String themeBgColor,
        String themeTextColor,
        String coverImageUrl) {

    public record TierView(
            Integer id,
            String name,
            BigDecimal price,
            Integer totalQuota,
            Integer soldCount,
            Integer availableQuota,
            boolean active) {}
}
