package com.percy.cursos.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Alta de una caja (solo Administrador). El código se normaliza a mayúsculas (ej. "caja 03" → "CAJA-03").
 */
public record CashRegisterCreateRequest(

        @NotBlank(message = "El código de la caja es obligatorio")
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9 -]{1,18}[A-Za-z0-9]$",
                message = "El código solo admite letras, números y guiones (3 a 20 caracteres)")
        String code,

        @NotBlank(message = "El nombre de la caja es obligatorio")
        @Size(min = 3, max = 60, message = "El nombre debe tener entre 3 y 60 caracteres")
        String name,

        @Size(max = 80, message = "La ubicación no puede superar 80 caracteres")
        String location,

        // Opcional (null = caja física). Boolean y no boolean: Jackson 3 rechaza primitivos ausentes en records
        Boolean virtualChannel) {

    public boolean isVirtual() {
        return Boolean.TRUE.equals(virtualChannel);
    }
}
