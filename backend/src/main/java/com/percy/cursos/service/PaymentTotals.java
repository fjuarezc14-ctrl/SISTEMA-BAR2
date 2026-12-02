package com.percy.cursos.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Acumulador de montos por método de pago con orden fijo (EFECTIVO, YAPE, PLIN, TARJETA).
 * Siempre expone las cuatro claves (en cero si no hubo cobros) para simplificar el frontend y los reportes.
 */
public final class PaymentTotals {

    public static final List<String> METHODS = List.of("EFECTIVO", "YAPE", "PLIN", "TARJETA");

    private final Map<String, BigDecimal> totals = new LinkedHashMap<>();

    public PaymentTotals() {
        METHODS.forEach(m -> totals.put(m, BigDecimal.ZERO));
    }

    public void add(String method, BigDecimal amount) {
        if (method == null || amount == null) {
            return;
        }
        totals.merge(method.trim().toUpperCase(), amount, BigDecimal::add);
    }

    public void addAll(PaymentTotals other) {
        other.totals.forEach(this::add);
    }

    public BigDecimal get(String method) {
        return totals.getOrDefault(method, BigDecimal.ZERO);
    }

    public BigDecimal total() {
        return scale(totals.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    /** Copia inmutable con montos a 2 decimales. */
    public Map<String, BigDecimal> asMap() {
        Map<String, BigDecimal> copy = new LinkedHashMap<>();
        totals.forEach((k, v) -> copy.put(k, scale(v)));
        return Collections.unmodifiableMap(copy);
    }

    public static BigDecimal scale(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }
}
