package com.percy.cursos.model;

/**
 * Estados del ciclo de vida de una sesión de atención en mesa.
 */
public enum TableSessionStatus {
    /** Mesa con pedido QR inicial esperando que un mozo la reclame. */
    WAITING_WAITER,
    /** Mesa atendida activamente por un mozo asignado. */
    ACTIVE,
    /** Sesión finalizada al liberar la mesa. */
    CLOSED
}
