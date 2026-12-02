package com.percy.cursos.controller;

import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import com.percy.cursos.service.storage.FileContent;

/**
 * Construcción uniforme de respuestas de imagen: tipo MIME detectado por el servidor,
 * visualización inline sin nombre original y política de caché según la sensibilidad del archivo.
 */
final class ImageResponses {

    private ImageResponses() {
    }

    static ResponseEntity<Resource> inline(FileContent file, CacheControl cacheControl) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .cacheControl(cacheControl)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().build().toString())
                .body(file.resource());
    }
}
