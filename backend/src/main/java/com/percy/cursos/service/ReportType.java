package com.percy.cursos.service;

import java.util.Arrays;
import com.percy.cursos.exception.ResourceNotFoundException;

public enum ReportType {
    CASH("cash", "Multicaja, turnos y medios de pago"),
    WAITER_CASH("waiter-cash", "Efectivo y rendiciones por mozo"),
    SALES("sales", "Ventas y ranking de carta"),
    STAFF("staff", "Rendimiento del personal"),
    ADMISSIONS("admissions", "Reservas, entradas y aforo"),
    INVENTORY("inventory", "Inventario, compras y mermas");

    private final String key;
    private final String title;

    ReportType(String key, String title) {
        this.key = key;
        this.title = title;
    }

    public String key() { return key; }
    public String title() { return title; }

    public static ReportType fromKey(String key) {
        return Arrays.stream(values()).filter(type -> type.key.equals(key)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Reporte no encontrado"));
    }
}
