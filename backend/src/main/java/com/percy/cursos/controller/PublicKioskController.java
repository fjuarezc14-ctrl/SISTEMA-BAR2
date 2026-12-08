package com.percy.cursos.controller;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.percy.cursos.dto.PublicKioskMenuResponse;
import com.percy.cursos.dto.PublicKioskOrderRequest;
import com.percy.cursos.dto.PublicKioskOrderResponse;
import com.percy.cursos.service.PublicKioskService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/**
 * Endpoints públicos (sin token JWT) para el kiosco de autopedido por QR en mesa.
 * Base URL: /api/v1/public/kiosk
 */
@RestController
@RequestMapping("/api/v1/public/kiosk")
public class PublicKioskController {

    private final PublicKioskService publicKioskService;

    public PublicKioskController(PublicKioskService publicKioskService) {
        this.publicKioskService = publicKioskService;
    }

    @PostMapping("/entry/{tableQrToken}")
    public ResponseEntity<PublicKioskService.SessionEntry> enterTable(@PathVariable String tableQrToken) {
        return ResponseEntity.ok(publicKioskService.enterTableByQrToken(tableQrToken));
    }

    @GetMapping("/s/{sessionToken}")
    public ResponseEntity<PublicKioskMenuResponse> loadMenuBySession(@PathVariable String sessionToken) {
        return ResponseEntity.ok(publicKioskService.loadKioskMenuBySession(sessionToken));
    }

    @GetMapping("/s/{sessionToken}/orders")
    public ResponseEntity<List<PublicKioskOrderResponse>> listOrdersBySession(@PathVariable String sessionToken) {
        return ResponseEntity.ok(publicKioskService.listOrdersBySession(sessionToken));
    }

    @PostMapping(value = "/s/{sessionToken}/orders", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<PublicKioskOrderResponse> placeOrderBySession(
            @PathVariable String sessionToken,
            @Valid @RequestPart("order") PublicKioskOrderRequest order,
            @RequestPart(value = "receipt", required = false) MultipartFile receipt,
            HttpServletRequest request) {
        String clientIp = request.getRemoteAddr();
        PublicKioskOrderResponse created = publicKioskService.placeOrderBySession(sessionToken, order, receipt, clientIp);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{qrToken}")
    public ResponseEntity<PublicKioskMenuResponse> loadMenu(@PathVariable String qrToken) {
        return ResponseEntity.ok(publicKioskService.loadKioskMenu(qrToken));
    }

    @GetMapping("/{qrToken}/orders")
    public ResponseEntity<List<PublicKioskOrderResponse>> listOrders(@PathVariable String qrToken) {
        return ResponseEntity.ok(publicKioskService.listCurrentSessionOrders(qrToken));
    }

    @PostMapping(value = "/{qrToken}/orders", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<PublicKioskOrderResponse> placeOrder(
            @PathVariable String qrToken,
            @Valid @RequestPart("order") PublicKioskOrderRequest order,
            @RequestPart(value = "receipt", required = false) MultipartFile receipt,
            HttpServletRequest request) {
        String clientIp = request.getRemoteAddr();
        PublicKioskOrderResponse created = publicKioskService.placeOrder(qrToken, order, receipt, clientIp);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
