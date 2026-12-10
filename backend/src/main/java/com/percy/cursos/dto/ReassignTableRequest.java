package com.percy.cursos.dto;

import java.util.List;

/**
 * Solicitud para reasignar una o varias mesas a una reserva desde el control de Puerta.
 */
public record ReassignTableRequest(
        Integer mesaId,
        List<Integer> mesaIds) {}
