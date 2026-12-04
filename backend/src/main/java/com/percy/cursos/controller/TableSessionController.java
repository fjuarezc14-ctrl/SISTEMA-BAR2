package com.percy.cursos.controller;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.TableSessionResponse;
import com.percy.cursos.dto.WaiterOptionResponse;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.TableSessionService;

/**
 * Controlador de sesiones de mesa: bolsa de espera, reclamo atómico de mozo,
 * transferencia de atención y cierre de sesión.
 * Base URL: /api/v1/table-sessions
 */
@RestController
@RequestMapping("/api/v1/table-sessions")
public class TableSessionController {

    private final TableSessionService tableSessionService;
    private final UsuarioRepository usuarioRepository;

    public TableSessionController(TableSessionService tableSessionService, UsuarioRepository usuarioRepository) {
        this.tableSessionService = tableSessionService;
        this.usuarioRepository = usuarioRepository;
    }

    @GetMapping("/active")
    @PreAuthorize("hasAnyRole('ADMIN', 'MESERO', 'CAJERO')")
    public ResponseEntity<List<TableSessionResponse>> listActive() {
        return ResponseEntity.ok(tableSessionService.listActiveSessions());
    }

    @PostMapping("/{id}/claim")
    @PreAuthorize("hasAnyRole('MESERO', 'ADMIN')")
    public ResponseEntity<TableSessionResponse> claim(@PathVariable Integer id, Authentication authentication) {
        Usuario waiter = resolveUser(authentication);
        return ResponseEntity.ok(tableSessionService.claimSession(id, waiter));
    }

    @GetMapping("/waiters")
    @PreAuthorize("hasAnyRole('MESERO', 'ADMIN')")
    public ResponseEntity<List<WaiterOptionResponse>> listWaiters() {
        return ResponseEntity.ok(tableSessionService.listWaiters());
    }

    @PostMapping("/{id}/reassign")
    @PreAuthorize("hasAnyRole('MESERO', 'ADMIN')")
    public ResponseEntity<TableSessionResponse> reassign(
            @PathVariable Integer id,
            @RequestParam Integer waiterId,
            Authentication authentication) {
        Usuario operator = resolveUser(authentication);
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        return ResponseEntity.ok(tableSessionService.reassignSession(id, waiterId, operator, isAdmin));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAnyRole('MESERO', 'CAJERO', 'ADMIN')")
    public ResponseEntity<TableSessionResponse> close(@PathVariable Integer id, Authentication authentication) {
        Usuario operator = resolveUser(authentication);
        return ResponseEntity.ok(tableSessionService.closeSession(id, operator));
    }

    private Usuario resolveUser(Authentication authentication) {
        return usuarioRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado"));
    }
}
