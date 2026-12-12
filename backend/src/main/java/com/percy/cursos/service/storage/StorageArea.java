package com.percy.cursos.service.storage;

/**
 * Áreas lógicas de almacenamiento de archivos subidos.
 * Cada área es un subdirectorio propio dentro de app.storage.base-dir, lo que aísla
 * los archivos públicos (QRs oficiales del bar) de los privados (capturas de pago de clientes).
 */
public enum StorageArea {

    /** QRs oficiales de Yape/Plin del local: lectura pública desde el kiosco. */
    RESERVATION_RECEIPT("reservation-receipts"),

    PAYMENT_QR("payment-qr"),

    /** Capturas de pago enviadas por clientes: solo personal autenticado (ADMIN, CAJERO, MESERO). */
    PAYMENT_RECEIPT("payment-receipts");

    private final String directoryName;

    StorageArea(String directoryName) {
        this.directoryName = directoryName;
    }

    public String getDirectoryName() {
        return directoryName;
    }
}
