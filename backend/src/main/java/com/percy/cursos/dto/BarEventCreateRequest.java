package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Creación o actualización de un evento con sus tarifas de entrada.
 */
public record BarEventCreateRequest(
        @NotBlank(message = "El nombre del evento es obligatorio")
        @Size(max = 120)
        String name,

        @Size(max = 250)
        String description,

        @NotNull(message = "La fecha del evento es obligatoria")
        LocalDate eventDate,

        @NotNull(message = "La hora de inicio es obligatoria")
        LocalTime startTime,

        LocalTime endTime,

        @NotNull(message = "El aforo máximo es obligatorio")
        @Min(value = 1, message = "El aforo mínimo es 1")
        Integer maxCapacity,

        @NotEmpty(message = "Debe definir al menos una tarifa de entrada")
        @Valid
        List<TierInput> tiers,

        @Size(max = 60) String themeBadge,
        @Size(max = 160) String themeSubtitle,
        @Size(max = 20) String themeAccentColor,
        @Size(max = 20) String themeBgColor,
        @Size(max = 20) String themeTextColor,
        @Size(max = 300) String coverImageUrl) {

    public BarEventCreateRequest(
            String name,
            String description,
            LocalDate eventDate,
            LocalTime startTime,
            LocalTime endTime,
            Integer maxCapacity,
            List<TierInput> tiers) {
        this(name, description, eventDate, startTime, endTime, maxCapacity, tiers,
                null, null, null, null, null, null);
    }

    public record TierInput(
            @NotBlank(message = "El nombre de la tarifa es obligatorio")
            @Size(max = 60)
            String name,

            @NotNull(message = "El precio es obligatorio")
            @DecimalMin(value = "0.00", message = "El precio no puede ser negativo")
            BigDecimal price,

            @NotNull(message = "El cupo total es obligatorio")
            @Min(value = 1, message = "El cupo mínimo es 1")
            Integer totalQuota) {}
}
