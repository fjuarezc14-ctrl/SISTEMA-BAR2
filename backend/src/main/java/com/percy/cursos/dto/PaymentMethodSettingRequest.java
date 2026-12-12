package com.percy.cursos.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Datos editables de un canal de cobro digital (solo Administrador).
 * El formato fino (nombre y celular peruano) se valida en el servicio tras sanear el texto.
 */
public record PaymentMethodSettingRequest(

        @Size(max = 80, message = "El nombre del titular no puede superar 80 caracteres")
        String holderName,

        @Size(max = 20, message = "El número de celular no es válido")
        String phoneNumber,

        @NotNull(message = "Indique si el canal está habilitado")
        Boolean enabled,
        Boolean reservationsEnabled) {
}
