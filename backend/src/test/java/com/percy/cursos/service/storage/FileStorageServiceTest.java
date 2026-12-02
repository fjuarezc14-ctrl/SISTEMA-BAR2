package com.percy.cursos.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ResourceNotFoundException;

/**
 * Pruebas unitarias del almacenamiento seguro: magic bytes, límite de tamaño, nombres UUID y path traversal.
 */
class FileStorageServiceTest {

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10};
    private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00};
    private static final byte[] WEBP = {0x52, 0x49, 0x46, 0x46, 0x24, 0x00, 0x00, 0x00, 0x57, 0x45, 0x42, 0x50, 0x56, 0x50};

    @TempDir
    Path tempDir;

    private FileStorageService service;

    @BeforeEach
    void setUp() {
        service = new FileStorageService(tempDir.toString(), 64);
    }

    @Test
    @DisplayName("Detecta JPEG, PNG y WEBP por su firma y genera nombres UUID con la extensión real")
    void storesAllowedFormatsWithRandomNames() throws Exception {
        StoredFile jpg = service.store(JPEG, "image/jpeg", StorageArea.PAYMENT_RECEIPT);
        StoredFile png = service.store(PNG, null, StorageArea.PAYMENT_RECEIPT);
        StoredFile webp = service.store(WEBP, "image/webp", StorageArea.PAYMENT_QR);

        assertTrue(jpg.fileName().endsWith(".jpg"));
        assertTrue(png.fileName().endsWith(".png"));
        assertTrue(webp.fileName().endsWith(".webp"));
        assertTrue(service.isValidStoredName(jpg.fileName()));
        assertTrue(Files.exists(tempDir.resolve("payment-qr").resolve(webp.fileName())));
        assertEquals("image/png", service.load(StorageArea.PAYMENT_RECEIPT, png.fileName()).contentType());
    }

    @Test
    @DisplayName("Rechaza contenido que no es imagen, tipo declarado incoherente, vacío y archivos grandes")
    void rejectsInvalidContent() {
        assertThrows(BadRequestException.class, () -> service.store("<?php echo 1; ?>".getBytes(), "image/png", StorageArea.PAYMENT_QR));
        assertThrows(BadRequestException.class, () -> service.store(PNG, "image/jpeg", StorageArea.PAYMENT_QR));
        assertThrows(BadRequestException.class, () -> service.store(new byte[0], "image/png", StorageArea.PAYMENT_QR));
        byte[] big = new byte[65];
        System.arraycopy(PNG, 0, big, 0, PNG.length);
        assertThrows(BadRequestException.class, () -> service.store(big, "image/png", StorageArea.PAYMENT_QR));
    }

    @Test
    @DisplayName("Bloquea path traversal y nombres que no fueron generados por el servidor")
    void blocksPathTraversal() {
        assertFalse(service.isValidStoredName("../../etc/passwd"));
        assertFalse(service.isValidStoredName("..\\..\\windows\\win.ini"));
        assertFalse(service.isValidStoredName("00000000-0000-0000-0000-000000000000.svg"));
        assertThrows(ResourceNotFoundException.class, () -> service.load(StorageArea.PAYMENT_RECEIPT, "../application.properties"));
        assertThrows(ResourceNotFoundException.class,
                () -> service.load(StorageArea.PAYMENT_RECEIPT, "00000000-0000-0000-0000-000000000000.png"));
    }

    @Test
    @DisplayName("Un archivo de un área no puede leerse desde otra área")
    void areasAreIsolated() {
        StoredFile receipt = service.store(PNG, "image/png", StorageArea.PAYMENT_RECEIPT);
        assertThrows(ResourceNotFoundException.class, () -> service.load(StorageArea.PAYMENT_QR, receipt.fileName()));
    }
}
