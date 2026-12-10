package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Solicitud de aprobación de una reserva pendiente con asignación de una o varias mesas y consumo mínimo.
 */
public record ApproveReservationRequest(
        List<Integer> mesaIds,
        BigDecimal minConsumption) {}
