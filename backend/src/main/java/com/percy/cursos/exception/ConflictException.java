package com.percy.cursos.exception;

// SEMANA 9: recurso duplicado → 409
public class ConflictException extends RuntimeException {

	public ConflictException(String message) {
        this("Conflict", message);
    }

    private final String code;

    public ConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() { return code; }

}
