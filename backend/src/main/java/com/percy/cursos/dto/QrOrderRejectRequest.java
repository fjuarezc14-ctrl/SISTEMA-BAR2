package com.percy.cursos.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Motivo obligatorio al rechazar un voucher o anular una orden QR antes de preparación.
 */
public record QrOrderRejectRequest(
        @NotBlank(message = "Debe indicar el motivo del rechazo")
        @Size(max = 200, message = "El motivo no debe exceder 200 caracteres")
        String reason) {}
