package com.percy.cursos.exception;

/**
 * Fallo de entrada/salida al guardar o leer archivos en disco (→ 500 genérico).
 * El detalle técnico se registra en el log; al cliente nunca se le expone la ruta interna.
 */
public class StorageException extends RuntimeException {

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
