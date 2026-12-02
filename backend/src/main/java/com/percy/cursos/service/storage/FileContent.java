package com.percy.cursos.service.storage;

import org.springframework.core.io.Resource;

/**
 * Archivo listo para ser servido por un controlador: recurso de lectura y su tipo MIME.
 */
public record FileContent(Resource resource, String contentType) {
}
