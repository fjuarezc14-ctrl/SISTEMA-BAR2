package com.percy.cursos.controller;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.AnularItemRequest;
import com.percy.cursos.dto.CobrarVentaRequest;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.Venta;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.VentaService;
import jakarta.validation.Valid;

/**
 * Controlador REST para pre-cuentas, cobros multi-método y emisión de comprobantes en JaranaBar.
 * Base URL: /api/v1/ventas
 */
@RestController
@RequestMapping("/api/v1/ventas")
public class VentaController {

    private final VentaService ventaService;
    private final UsuarioRepository usuarioRepository;

    public VentaController(VentaService ventaService, UsuarioRepository usuarioRepository) {
        this.ventaService = ventaService;
        this.usuarioRepository = usuarioRepository;
    }

    // 1. Listar todas las ventas emitidas
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO')")
    public ResponseEntity<List<Venta>> listarTodas() {
        return ResponseEntity.ok(ventaService.listarTodas());
    }

    // 2. Obtener comprobante de venta puntual por ID
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO')")
    public ResponseEntity<Venta> obtenerPorId(@PathVariable Integer id) {
        return ResponseEntity.ok(ventaService.obtenerPorId(id));
    }

    // 3. Generar pre-cuenta por mesa (coloca la mesa en amarillo PIDIENDO_CUENTA)
    // POST: no es una lectura pura, cambia la mesa a PIDIENDO_CUENTA
    @PostMapping("/mesa/{mesaId}/pre-cuenta")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'MESERO')")
    public ResponseEntity<Pedido> obtenerPreCuentaPorMesa(@PathVariable Integer mesaId, Authentication authentication) {
        Usuario operator = usuarioRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado."));
        Pedido preCuenta = ventaService.obtenerPreCuentaPorMesa(mesaId, operator);
        return ResponseEntity.ok(preCuenta);
    }

    // 4. Cobrar cuenta (mesa o venta rápida): valida montos, calcula vuelto, acumula en caja y emite comprobante
    @PostMapping("/cobrar")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'MESERO')")
    public ResponseEntity<Venta> cobrarCuenta(
            @Valid @RequestBody CobrarVentaRequest req,
            Authentication authentication) {
        Usuario cajero = usuarioRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Cajero no encontrado: " + authentication.getName()));

        Venta venta = ventaService.cobrarCuenta(req, cajero);
        return ResponseEntity.status(HttpStatus.CREATED).body(venta);
    }

    // 5. Anular un comprobante emitido del turno abierto (requiere PIN de Administrador y motivo)
    @PostMapping("/{id}/anular")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO')")
    public ResponseEntity<Venta> anularVenta(
            @PathVariable Integer id,
            @Valid @RequestBody AnularItemRequest req,
            Authentication authentication) {
        return ResponseEntity.ok(ventaService.anularVenta(id, req, authentication.getName()));
    }
}
