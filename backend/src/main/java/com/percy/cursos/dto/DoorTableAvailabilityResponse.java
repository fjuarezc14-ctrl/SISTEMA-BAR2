package com.percy.cursos.dto;

import java.util.List;

/**
 * Disponibilidad de mesas para reservas en Puerta, incluyendo el estado actual en salón.
 */
public record DoorTableAvailabilityResponse(
        String requestedDateTime,
        List<DoorAvailableTable> tables) {

    public record DoorAvailableTable(
            Integer id,
            String tableNumber,
            Integer capacity,
            boolean available,
            String tableStatus) {}
}
