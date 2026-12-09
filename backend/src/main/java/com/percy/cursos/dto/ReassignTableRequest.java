package com.percy.cursos.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Solicitud para reasignar la mesa de una reserva desde el control de Puerta.
 */
public record ReassignTableRequest(
        @NotNull(message = "Debes seleccionar una mesa")
        Integer mesaId) {}
