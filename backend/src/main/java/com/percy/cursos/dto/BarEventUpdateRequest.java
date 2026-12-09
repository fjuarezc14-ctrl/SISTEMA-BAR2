package com.percy.cursos.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BarEventUpdateRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 250) String description,
        @NotNull LocalDate eventDate,
        @NotNull LocalTime startTime,
        LocalTime endTime,
        @NotNull @Min(1) Integer maxCapacity,
        @Size(max = 60) String themeBadge,
        @Size(max = 160) String themeSubtitle,
        @Size(max = 20) String themeAccentColor,
        @Size(max = 20) String themeBgColor,
        @Size(max = 20) String themeTextColor,
        @Size(max = 300) String coverImageUrl) {

    public BarEventUpdateRequest(
            String name,
            String description,
            LocalDate eventDate,
            LocalTime startTime,
            LocalTime endTime,
            Integer maxCapacity) {
        this(name, description, eventDate, startTime, endTime, maxCapacity,
                null, null, null, null, null, null);
    }
}
