package com.percy.cursos.dto;

import java.util.List;

/**
 * Mesas disponibles para una fecha/hora solicitada en el formulario público de reservas.
 */
public record PublicReservationAvailabilityResponse(
        String requestedDateTime,
        List<AvailableTable> tables) {

    public record AvailableTable(
            Integer id,
            String tableNumber,
            Integer capacity,
            boolean available) {}
}
