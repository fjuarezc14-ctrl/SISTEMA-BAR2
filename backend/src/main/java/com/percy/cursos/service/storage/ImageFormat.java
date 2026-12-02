package com.percy.cursos.service.storage;

import java.util.Arrays;
import java.util.Optional;

/**
 * Formatos de imagen aceptados y su detección por firma binaria (magic bytes).
 * Nunca se confía en la extensión ni en el Content-Type declarado por el cliente:
 * el tipo real se deduce de los primeros bytes del archivo.
 */
public enum ImageFormat {

    JPEG("image/jpeg", "jpg"),
    PNG("image/png", "png"),
    WEBP("image/webp", "webp");

    // Firmas de cabecera de cada formato
    private static final byte[] JPEG_SIGNATURE = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] RIFF_SIGNATURE = {0x52, 0x49, 0x46, 0x46}; // "RIFF"
    private static final byte[] WEBP_SIGNATURE = {0x57, 0x45, 0x42, 0x50}; // "WEBP" (offset 8)

    private final String mimeType;
    private final String extension;

    ImageFormat(String mimeType, String extension) {
        this.mimeType = mimeType;
        this.extension = extension;
    }

    public String getMimeType() {
        return mimeType;
    }

    public String getExtension() {
        return extension;
    }

    /** Detecta el formato real a partir del contenido binario; vacío si no es una imagen permitida. */
    public static Optional<ImageFormat> detect(byte[] content) {
        if (content == null) {
            return Optional.empty();
        }
        if (startsWith(content, 0, JPEG_SIGNATURE)) {
            return Optional.of(JPEG);
        }
        if (startsWith(content, 0, PNG_SIGNATURE)) {
            return Optional.of(PNG);
        }
        if (startsWith(content, 0, RIFF_SIGNATURE) && startsWith(content, 8, WEBP_SIGNATURE)) {
            return Optional.of(WEBP);
        }
        return Optional.empty();
    }

    /** Busca el formato correspondiente a una extensión de archivo ya almacenado. */
    public static Optional<ImageFormat> fromExtension(String extension) {
        return Arrays.stream(values())
                .filter(f -> f.extension.equalsIgnoreCase(extension))
                .findFirst();
    }

    /** Indica si el Content-Type declarado por el cliente es coherente con el formato detectado. */
    public boolean matchesDeclaredType(String declaredContentType) {
        if (declaredContentType == null || declaredContentType.isBlank()) {
            return true; // Algunos navegadores móviles no lo envían: manda la firma binaria
        }
        String normalized = declaredContentType.trim().toLowerCase();
        return normalized.equals(mimeType) || (this == JPEG && normalized.equals("image/jpg"));
    }

    private static boolean startsWith(byte[] content, int offset, byte[] signature) {
        if (content.length < offset + signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (content[offset + i] != signature[i]) {
                return false;
            }
        }
        return true;
    }
}
