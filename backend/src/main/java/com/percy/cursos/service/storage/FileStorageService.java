package com.percy.cursos.service.storage;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.exception.StorageException;

/**
 * Almacenamiento seguro de imágenes subidas (QRs oficiales y capturas de pago).
 *
 * Reglas de seguridad:
 *  - Tamaño máximo configurable (por defecto 3 MB) y archivo no vacío.
 *  - Tipo real detectado por magic bytes (JPEG, PNG, WEBP); el Content-Type declarado debe coincidir.
 *  - El nombre se genera en el servidor (UUID aleatorio + extensión real): jamás se usa el nombre del cliente.
 *  - Lectura y borrado solo aceptan nombres con el formato generado y se verifica que la ruta
 *    resuelta permanezca dentro del directorio del área (bloqueo de path traversal).
 */
@Service
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);

    // Único formato de nombre aceptado al leer/borrar: UUID en minúsculas + extensión permitida
    private static final Pattern STORED_NAME_PATTERN = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png|webp)$");

    private final Path baseDirectory;
    private final long maxFileSizeBytes;

    public FileStorageService(
            @Value("${app.storage.base-dir:uploads}") String baseDir,
            @Value("${app.storage.max-file-size-bytes:3145728}") long maxFileSizeBytes) {
        this.baseDirectory = Paths.get(baseDir).toAbsolutePath().normalize();
        this.maxFileSizeBytes = maxFileSizeBytes;
    }

    /** Guarda una imagen recibida por multipart dentro del área indicada. */
    public StoredFile store(MultipartFile file, StorageArea area) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Debe adjuntar una imagen");
        }
        ensureWithinSizeLimit(file.getSize());
        try {
            return store(file.getBytes(), file.getContentType(), area);
        } catch (IOException ex) {
            log.error("event=file_read_failed area={} size={}", area, file.getSize(), ex);
            throw new StorageException("No se pudo leer el archivo recibido", ex);
        }
    }

    /** Núcleo testeable: valida el contenido binario y lo persiste con un nombre aleatorio. */
    public StoredFile store(byte[] content, String declaredContentType, StorageArea area) {
        if (content == null || content.length == 0) {
            throw new BadRequestException("Debe adjuntar una imagen");
        }
        ensureWithinSizeLimit(content.length);

        ImageFormat format = ImageFormat.detect(content)
                .orElseThrow(() -> new BadRequestException("Formato no permitido: solo se aceptan imágenes JPG, PNG o WEBP"));
        if (!format.matchesDeclaredType(declaredContentType)) {
            throw new BadRequestException("El tipo de archivo declarado no coincide con su contenido real");
        }

        String fileName = UUID.randomUUID() + "." + format.getExtension();
        Path target = resolveSafely(area, fileName);
        try {
            Files.createDirectories(target.getParent());
            // CREATE_NEW: nunca sobrescribe un archivo existente
            Files.write(target, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (FileAlreadyExistsException ex) {
            log.error("event=file_name_collision area={} file={}", area, fileName, ex);
            throw new StorageException("No se pudo guardar el archivo", ex);
        } catch (IOException ex) {
            log.error("event=file_write_failed area={} file={}", area, fileName, ex);
            throw new StorageException("No se pudo guardar el archivo", ex);
        }

        log.info("event=file_stored area={} file={} type={} size={}", area, fileName, format.getMimeType(), content.length);
        return new StoredFile(fileName, format.getMimeType(), content.length);
    }

    /** Obtiene un archivo almacenado para servirlo; 404 si el nombre no es válido o no existe. */
    public FileContent load(StorageArea area, String fileName) {
        if (!isValidStoredName(fileName)) {
            throw new ResourceNotFoundException("Archivo no encontrado");
        }
        Path path = resolveSafely(area, fileName);
        if (!Files.isRegularFile(path)) {
            throw new ResourceNotFoundException("Archivo no encontrado");
        }
        String extension = fileName.substring(fileName.lastIndexOf('.') + 1);
        String contentType = ImageFormat.fromExtension(extension)
                .map(ImageFormat::getMimeType)
                .orElseThrow(() -> new ResourceNotFoundException("Archivo no encontrado"));
        return new FileContent(new FileSystemResource(path), contentType);
    }

    /**
     * Elimina un archivo reemplazado (ej. QR anterior). Un fallo aquí no debe revertir la operación
     * de negocio, por eso se registra en el log como advertencia y no se propaga.
     */
    public void deleteQuietly(StorageArea area, String fileName) {
        if (!isValidStoredName(fileName)) {
            return;
        }
        Path path = resolveSafely(area, fileName);
        try {
            Files.deleteIfExists(path);
            log.info("event=file_deleted area={} file={}", area, fileName);
        } catch (IOException ex) {
            log.warn("event=file_delete_failed area={} file={} reason={}", area, fileName, ex.getMessage());
        }
    }

    /** También recoge archivos huérfanos tras un fallo entre la escritura y el commit. */
    public void purgeReservationReceipts(java.time.Instant before) {
        StorageArea area = StorageArea.RESERVATION_RECEIPT;
        Path dir = baseDirectory.resolve(area.getDirectoryName());
        if (!Files.isDirectory(dir)) return;
        try (var files = Files.list(dir)) {
            files.filter(p -> isValidStoredName(p.getFileName().toString())).forEach(p -> {
                try {
                    if (!Files.getLastModifiedTime(p).toInstant().isAfter(before)) {
                        deleteQuietly(area, p.getFileName().toString());
                    }
                } catch (IOException ex) {
                    log.warn("event=receipt_expiry_check_failed", ex);
                }
            });
        } catch (IOException ex) {
            log.error("event=receipt_purge_failed", ex);
        }
    }

    /** true si el nombre tiene exactamente el formato generado por este servicio. */
    public boolean isValidStoredName(String fileName) {
        return fileName != null && STORED_NAME_PATTERN.matcher(fileName).matches();
    }

    public long getMaxFileSizeBytes() {
        return maxFileSizeBytes;
    }

    private void ensureWithinSizeLimit(long size) {
        if (size > maxFileSizeBytes) {
            long maxMb = Math.max(1, maxFileSizeBytes / (1024 * 1024));
            throw new BadRequestException("La imagen supera el tamaño máximo permitido de " + maxMb + " MB");
        }
    }

    // Resuelve la ruta final y garantiza que no escape del directorio del área
    private Path resolveSafely(StorageArea area, String fileName) {
        Path areaDirectory = baseDirectory.resolve(area.getDirectoryName()).normalize();
        Path resolved = areaDirectory.resolve(fileName).normalize();
        if (!resolved.startsWith(areaDirectory) || !resolved.getParent().equals(areaDirectory)) {
            log.warn("event=path_traversal_blocked area={} requested={}", area, fileName);
            throw new BadRequestException("Nombre de archivo no válido");
        }
        return resolved;
    }
}
