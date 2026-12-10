package com.percy.cursos.dto;

import java.util.List;

/**
 * Disponibilidad de mesas para reservas en Puerta, incluyendo zona, aforo y estado actual.
 */
public record DoorTableAvailabilityResponse(
        String requestedDateTime,
        List<DoorAvailableTable> tables) {

    public record DoorAvailableTable(
            Integer id,
            String tableNumber,
            Integer capacity,
            Integer maxCapacity,
            String zoneName,
            boolean available,
            String tableStatus) {}
}
