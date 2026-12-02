package com.percy.cursos.controller;

import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.percy.cursos.dto.PaymentMethodSettingRequest;
import com.percy.cursos.dto.PaymentMethodSettingResponse;
import com.percy.cursos.service.PaymentMethodSettingService;
import jakarta.validation.Valid;

/**
 * Administración de los QRs oficiales de Yape y Plin del bar (solo Administrador).
 * Base URL: /api/v1/payment-method-settings
 */
@RestController
@RequestMapping("/api/v1/payment-method-settings")
@PreAuthorize("hasRole('ADMIN')")
public class PaymentMethodSettingController {

    private final PaymentMethodSettingService service;

    public PaymentMethodSettingController(PaymentMethodSettingService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<List<PaymentMethodSettingResponse>> list() {
        return ResponseEntity.ok(service.listAll());
    }

    @PutMapping("/{channel}")
    public ResponseEntity<PaymentMethodSettingResponse> update(
            @PathVariable String channel,
            @Valid @RequestBody PaymentMethodSettingRequest req) {
        return ResponseEntity.ok(service.update(channel, req));
    }

    // Subida de la imagen del QR (multipart, campo "file"; JPG/PNG/WEBP hasta 3 MB)
    @PostMapping(value = "/{channel}/qr-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<PaymentMethodSettingResponse> uploadQrImage(
            @PathVariable String channel,
            @RequestPart("file") MultipartFile file) {
        return ResponseEntity.ok(service.uploadQrImage(channel, file));
    }

    // Vista previa para el Administrador (también si el canal está deshabilitado)
    @GetMapping("/{channel}/qr-image")
    public ResponseEntity<Resource> qrImage(@PathVariable String channel) {
        return ImageResponses.inline(service.loadQrImageForAdmin(channel), CacheControl.noStore());
    }
}
