package com.percy.cursos.controller;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.QrOrderRejectRequest;
import com.percy.cursos.dto.QrOrderSummaryResponse;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.QrOrderWorkflowService;
import jakarta.validation.Valid;

/**
 * Flujo operativo de órdenes QR para Mozos y Caja:
 * verificación de capturas digitales, cobro en mesa, liquidación en caja y rechazo.
 * Base URL: /api/v1/qr-orders
 */
@RestController
@RequestMapping("/api/v1/qr-orders")
public class QrOrderController {

    private final QrOrderWorkflowService workflowService;
    private final UsuarioRepository usuarioRepository;

    public QrOrderController(QrOrderWorkflowService workflowService, UsuarioRepository usuarioRepository) {
        this.workflowService = workflowService;
        this.usuarioRepository = usuarioRepository;
    }

    @GetMapping("/pending")
    @PreAuthorize("hasAnyRole('ADMIN', 'MESERO', 'CAJERO')")
    public ResponseEntity<List<QrOrderSummaryResponse>> listPending(Authentication authentication) {
        return ResponseEntity.ok(workflowService.listPendingOrders(resolveUser(authentication)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'MESERO', 'CAJERO')")
    public ResponseEntity<QrOrderSummaryResponse> getOne(
            @PathVariable Integer id,
            Authentication authentication) {
        return ResponseEntity.ok(workflowService.getOrderSummary(id, resolveUser(authentication)));
    }

    @PostMapping("/{id}/settle-pos")
    @PreAuthorize("hasAnyRole('ADMIN', 'MESERO', 'CAJERO')")
    public ResponseEntity<QrOrderSummaryResponse> settleInPos(
            @PathVariable Integer id,
            @Valid @RequestBody QrOrderWorkflowService.SettleQrPosRequest req,
            Authentication authentication) {
        return ResponseEntity.ok(workflowService.settleInPos(id, req, resolveUser(authentication)));
    }

    @PostMapping("/{id}/verify-digital")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'MESERO')")
    public ResponseEntity<QrOrderSummaryResponse> verifyDigital(
            @PathVariable Integer id,
            Authentication authentication) {
        return ResponseEntity.ok(workflowService.verifyDigitalPayment(id, resolveUser(authentication)));
    }

    @PostMapping("/{id}/collect-cash")
    @PreAuthorize("hasAnyRole('ADMIN', 'MESERO', 'CAJERO')")
    public ResponseEntity<QrOrderSummaryResponse> collectCash(
            @PathVariable Integer id,
            Authentication authentication) {
        return ResponseEntity.ok(workflowService.collectCashInTable(id, resolveUser(authentication)));
    }

    @PostMapping("/{id}/settle-cash")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO')")
    public ResponseEntity<QrOrderSummaryResponse> settleCash(
            @PathVariable Integer id,
            Authentication authentication) {
        return ResponseEntity.ok(workflowService.settleCashInRegister(id, resolveUser(authentication)));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'MESERO')")
    public ResponseEntity<QrOrderSummaryResponse> reject(
            @PathVariable Integer id,
            @Valid @RequestBody QrOrderRejectRequest req,
            Authentication authentication) {
        return ResponseEntity.ok(workflowService.rejectOrder(id, req, resolveUser(authentication)));
    }

    private Usuario resolveUser(Authentication authentication) {
        return usuarioRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado"));
    }
}
