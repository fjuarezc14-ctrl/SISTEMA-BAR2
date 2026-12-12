package com.percy.cursos.exception;

public class TableUnavailableException extends ConflictException {
    public TableUnavailableException() {
        super("Se acaba de ocupar la última mesa de esta zona. Elige otra zona o fecha");
    }
}
