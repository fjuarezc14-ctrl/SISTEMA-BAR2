package com.percy.cursos.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Lectura de código QR o código alfanumérico de entrada en el escáner de puerta.
 */
public record ScanTicketRequest(
        @NotBlank(message = "Debe escanear o ingresar el código del ticket")
        @Size(max = 80)
        String tokenOrCode) {}
