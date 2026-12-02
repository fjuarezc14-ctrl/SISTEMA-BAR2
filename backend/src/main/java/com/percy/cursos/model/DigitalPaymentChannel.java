package com.percy.cursos.model;

import java.util.Arrays;
import java.util.Optional;

/**
 * Billeteras digitales aceptadas por el bar (pagos con QR).
 */
public enum DigitalPaymentChannel {
    YAPE,
    PLIN;

    /** Convierte un texto de entrada (ruta o JSON) sin lanzar excepción si no es válido. */
    public static Optional<DigitalPaymentChannel> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toUpperCase();
        return Arrays.stream(values()).filter(c -> c.name().equals(normalized)).findFirst();
    }
}
