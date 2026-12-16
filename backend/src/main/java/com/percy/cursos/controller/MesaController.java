package com.percy.cursos.controller;

import java.util.List;
import org.springframework.security.core.Authentication;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.UsuarioRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.MesaDTO;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.service.MesaService;
import jakarta.validation.Valid;

/**
 * Controlador REST para la gestión de salones y ciclo de vida de mesas en JaranaBar.
 * Base URL: /api/v1/mesas
 */
@RestController
@RequestMapping("/api/v1/mesas")
@PreAuthorize("hasAnyRole('ADMIN','CAJERO','MESERO')")
public class MesaController {

    private final MesaService mesaService;

    private final UsuarioRepository users;

    public MesaController(MesaService mesaService, UsuarioRepository users) {
        this.users = users;
        this.mesaService = mesaService;
    }

    private Usuario operator(Authentication auth) {
        return users.findByUsername(auth.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado"));
    }

    // 1. Listar todas las mesas ordenadas (para la cuadrícula interactiva de salón)
    @GetMapping
    public ResponseEntity<List<Mesa>> listarTodas() {
        return ResponseEntity.ok(mesaService.listarTodas());
    }

    // 2. Filtrar mesas por estado (LIBRE, OCUPADA, PIDIENDO_CUENTA)
    @GetMapping("/estado/{estado}")
    public ResponseEntity<List<Mesa>> listarPorEstado(@PathVariable String estado) {
        return ResponseEntity.ok(mesaService.listarPorEstado(estado));
    }

    // 3. Obtener mesa puntual por ID
    @GetMapping("/{id}")
    public ResponseEntity<Mesa> obtenerPorId(@PathVariable Integer id) {
        return ResponseEntity.ok(mesaService.obtenerPorId(id));
    }

    // 4. Crear nueva mesa en el plano del bar (solo Administrador)
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Mesa> crear(@Valid @RequestBody MesaDTO dto) {
        Mesa nueva = mesaService.crear(dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(nueva);
    }

    // 5. Actualizar capacidad o identificador de mesa (solo Administrador)
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Mesa> actualizar(@PathVariable Integer id, @Valid @RequestBody MesaDTO dto) {
        return ResponseEntity.ok(mesaService.actualizar(id, dto));
    }

    // 6. Eliminar mesa física si está libre y sin pedidos históricos activos (solo Administrador)
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> eliminar(@PathVariable Integer id) {
        mesaService.eliminar(id);
        return ResponseEntity.noContent().build();
    }

    // 7. Apertura manual de mesa
    @PostMapping("/{id}/abrir")
    public ResponseEntity<Mesa> abrirMesa(@PathVariable Integer id, Authentication auth) {
        return ResponseEntity.ok(mesaService.abrirMesa(id, operator(auth)));
    }

    // 8. Solicitud de pre-cuenta (cambia mesa a color amarillo PIDIENDO_CUENTA)
    @PostMapping("/{id}/solicitar-cuenta")
    public ResponseEntity<Mesa> solicitarCuenta(@PathVariable Integer id, Authentication auth) {
        return ResponseEntity.ok(mesaService.solicitarCuenta(id, operator(auth)));
    }

    // 9. Liberar mesa manualmente (regresa a color verde LIBRE)
    @PostMapping("/{id}/liberar")
    public ResponseEntity<Mesa> liberarMesa(@PathVariable Integer id, Authentication auth) {
        return ResponseEntity.ok(mesaService.liberarMesa(id, operator(auth)));
    }

    // 10. Trasladar comanda activa de una mesa a otra mesa libre
    @PostMapping("/trasladar")
    public ResponseEntity<Void> trasladarMesa(
            @RequestParam Integer origenId,
            @RequestParam Integer destinoId, Authentication auth) {
        mesaService.trasladarMesa(origenId, destinoId, operator(auth));
        return ResponseEntity.ok().build();
    }

    // 11. Fusionar cuentas de dos mesas ocupadas (juntar mesas)
    @PostMapping("/fusionar")
    public ResponseEntity<Void> fusionarMesas(
            @RequestParam Integer origenId,
            @RequestParam Integer destinoId, Authentication auth) {
        mesaService.fusionarMesas(origenId, destinoId, operator(auth));
        return ResponseEntity.ok().build();
    }

    // 12. Habilitar o pausar autopedido QR de una mesa (solo Administrador)
    @PatchMapping("/{id}/qr-toggle")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Mesa> toggleQr(@PathVariable Integer id, @RequestParam boolean enabled) {
        return ResponseEntity.ok(mesaService.toggleQrEnabled(id, enabled));
    }

    // 13. Regenerar token QR físico de una mesa (invalida impresiones previas)
    @PostMapping("/{id}/qr-regenerate")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Mesa> regenerateQr(@PathVariable Integer id) {
        return ResponseEntity.ok(mesaService.regenerateQrToken(id));
    }
}