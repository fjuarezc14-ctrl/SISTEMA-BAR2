package com.percy.cursos.controller;

import java.time.Duration;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.PublicPaymentMethodResponse;
import com.percy.cursos.service.PaymentMethodSettingService;

/**
 * Lectura pública (sin token) de los canales Yape/Plin habilitados para el kiosco de autopedido.
 * Base URL: /api/v1/public/payment-methods
 */
@RestController
@RequestMapping("/api/v1/public/payment-methods")
public class PublicPaymentMethodController {

    private final PaymentMethodSettingService service;

    public PublicPaymentMethodController(PaymentMethodSettingService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<List<PublicPaymentMethodResponse>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(service.listPublic());
    }

    // La URL incluye ?v=<versión>, por eso la imagen puede cachearse unos minutos en el celular del cliente
    @GetMapping("/{channel}/qr-image")
    public ResponseEntity<Resource> qrImage(@PathVariable String channel) {
        return ImageResponses.inline(service.loadPublicQrImage(channel), CacheControl.maxAge(Duration.ofMinutes(10)).cachePublic());
    }
}
