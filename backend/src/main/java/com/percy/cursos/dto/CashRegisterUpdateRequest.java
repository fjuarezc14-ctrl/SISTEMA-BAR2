package com.percy.cursos.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Edición de una caja (solo Administrador). El código es inmutable porque otros módulos
 * lo usan como identificador estable (CAJA-PUERTA, CAJA-DIGITAL).
 */
public record CashRegisterUpdateRequest(

        @NotBlank(message = "El nombre de la caja es obligatorio")
        @Size(min = 3, max = 60, message = "El nombre debe tener entre 3 y 60 caracteres")
        String name,

        @Size(max = 80, message = "La ubicación no puede superar 80 caracteres")
        String location,

        @NotNull(message = "Indique si la caja es un canal virtual")
        Boolean virtualChannel,

        @NotNull(message = "Indique si la caja está activa")
        Boolean active) {
}
