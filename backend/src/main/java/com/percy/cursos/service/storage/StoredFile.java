package com.percy.cursos.service.storage;

/**
 * Resultado de guardar un archivo: nombre aleatorio generado por el servidor (UUID + extensión real),
 * tipo MIME detectado por firma binaria y tamaño en bytes.
 */
public record StoredFile(String fileName, String contentType, long sizeBytes) {
}
