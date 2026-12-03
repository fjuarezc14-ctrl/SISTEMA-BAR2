package com.percy.cursos.dto;

import java.math.BigDecimal;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Emisión de una o más entradas QR desde Puerta o Preventa.
 */
public record IssueTicketsRequest(
        @NotNull(message = "Debe seleccionar una tarifa")
        Integer tierId,

        @NotNull(message = "La cantidad es obligatoria")
        @Min(value = 1, message = "Mínimo 1 entrada")
        @Max(value = 20, message = "Máximo 20 entradas por emisión")
        Integer quantity,

        @Size(max = 100)
        String attendeeName,

        @Size(max = 15)
        String attendeeDni,

        String paymentMethod,

        BigDecimal cashReceived,

        @Size(max = 50)
        String operationReference,

        /** Si el ingreso ocurre inmediatamente en puerta, se marcan ya usadas y suman al aforo. */
        boolean admitImmediately) {}
