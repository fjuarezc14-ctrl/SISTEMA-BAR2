package com.percy.cursos.model;

/**
 * Estados de verificación y liquidación de una orden realizada por QR en mesa.
 */
public enum QrPaymentStatus {
    /** Pago 100% digital (Yape/Plin) con captura pendiente de verificación en Caja o Mozo. */
    PENDING_DIGITAL_VERIFY,
    /** Pago en efectivo o mixto esperando que el mozo cobre en la mesa. */
    PENDING_WAITER_CASH,
    /** Efectivo cobrado por el mozo en mesa (pedido ya en KDS), pendiente de entrega a una caja física. */
    COLLECTED_BY_WAITER,
    /** Pago verificado y liquidado definitivamente en un turno de caja (Venta + Pago generados). */
    VERIFIED_AND_SETTLED,
    /** Voucher inválido o pedido rechazado/anulado antes de entrar a preparación. */
    REJECTED
}
