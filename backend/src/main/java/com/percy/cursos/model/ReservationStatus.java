package com.percy.cursos.model;

/**
 * Estados del ciclo de vida de una reserva web con lista de invitados.
 */
public enum ReservationStatus {
    PENDING_PAYMENT,
    EXPIRED,
    PENDING_APPROVAL,
    CONFIRMED,
    PARTIAL_CHECKIN,
    COMPLETED_CHECKIN,
    CANCELLED,
    NO_SHOW
}
