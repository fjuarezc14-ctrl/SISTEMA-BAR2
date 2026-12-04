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
        @NotNull @Min(1) Integer maxCapacity) {}
