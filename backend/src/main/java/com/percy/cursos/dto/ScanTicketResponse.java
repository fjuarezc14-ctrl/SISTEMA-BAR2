package com.percy.cursos.dto;

/**
 * Resultado inmediato del escáner antifraude en puerta.
 */
public record ScanTicketResponse(
        boolean admitted,
        String message,
        IssuedTicketResponse ticket,
        Integer currentAttendance,
        Integer maxCapacity) {}
