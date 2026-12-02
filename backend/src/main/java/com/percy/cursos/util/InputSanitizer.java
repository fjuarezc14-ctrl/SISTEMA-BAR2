package com.percy.cursos.util;

import java.util.regex.Pattern;

/**
 * Utilidades de saneamiento de texto libre recibido desde clientes (staff o público).
 * Complementa a Bean Validation: primero se normaliza el texto y luego se valida su formato.
 */
public final class InputSanitizer {

    // Caracteres de control (incluye saltos de línea y tabulaciones) que no deben persistirse en campos cortos
    private static final Pattern CONTROL_CHARS = Pattern.compile("\\p{Cntrl}");
    private static final Pattern MULTIPLE_SPACES = Pattern.compile("\\s{2,}");
    private static final Pattern NON_DIGITS = Pattern.compile("\\D");

    private InputSanitizer() {
    }

    /**
     * Elimina caracteres de control, colapsa espacios repetidos y recorta extremos.
     * Devuelve null si el resultado queda vacío.
     */
    public static String cleanText(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = CONTROL_CHARS.matcher(value).replaceAll(" ");
        cleaned = MULTIPLE_SPACES.matcher(cleaned).replaceAll(" ").trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    /** Conserva solo los dígitos (ej. teléfonos escritos con espacios o guiones). */
    public static String digitsOnly(String value) {
        if (value == null) {
            return null;
        }
        String digits = NON_DIGITS.matcher(value).replaceAll("");
        return digits.isEmpty() ? null : digits;
    }

    /** Texto limpio en mayúsculas (códigos internos como CAJA-01). */
    public static String cleanCode(String value) {
        String cleaned = cleanText(value);
        return cleaned == null ? null : cleaned.toUpperCase().replace(' ', '-');
    }
}
