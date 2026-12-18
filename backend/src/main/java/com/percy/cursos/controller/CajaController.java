package com.percy.cursos.controller;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.AperturaCajaRequest;
import com.percy.cursos.dto.CierreCajaRequest;
import com.percy.cursos.dto.OpeningChecklist;
import com.percy.cursos.dto.ResumenPendientesCajaDTO;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.TurnoCajaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;

/**
 * Controlador REST para el control de turnos de caja y arqueo ciego en JaranaBar (Multicaja).
 * Cada operador trabaja sobre SU turno abierto; el Administrador supervisa el consolidado
 * en /api/v1/cash-registers/consolidated-summary.
 * Base URL: /api/v1/caja
 */
@RestController
@RequestMapping("/api/v1/caja")
public class CajaController {

    private final TurnoCajaService turnoCajaService;
    private final UsuarioRepository usuarioRepository;

    public CajaController(TurnoCajaService turnoCajaService, UsuarioRepository usuarioRepository) {
        this.turnoCajaService = turnoCajaService;
        this.usuarioRepository = usuarioRepository;
    }

    // 1. Turno activo del operador (el Administrador sin turno propio ve el último turno abierto del local)
    // Arqueo ciego: solo el Administrador ve los totales del sistema mientras el turno está abierto
    @GetMapping("/turno-actual")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'HOST')")
    public ResponseEntity<TurnoCaja> obtenerTurnoActual(Authentication authentication) {
        TurnoCaja turno = turnoCajaService.obtenerTurnoActual(usuarioActual(authentication), esAdmin(authentication));
        return ResponseEntity.ok(vistaSegunRol(turno, authentication));
    }

    // 2. ¿El operador tiene turno abierto? (abierto) y ¿hay alguna caja operando en el local? (anyShiftOpen)
    @GetMapping("/hay-turno-abierto")
    public ResponseEntity<Map<String, Boolean>> hayTurnoAbierto(Authentication authentication) {
        Usuario operator = usuarioActual(authentication);
        return ResponseEntity.ok(Map.of(
                "abierto", turnoCajaService.hayTurnoAbierto(operator),
                "doorShiftOpen", turnoCajaService.hasOpenDoorShift(operator),
                "anyShiftOpen", turnoCajaService.isOperationOpenFor(operator)));
    }

    // 3. Listar historial de turnos pasados con sus diferencias de arqueo (Admin o Cajero)
    @GetMapping("/historial")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO')")
    public ResponseEntity<List<TurnoCaja>> listarHistorial(Authentication authentication) {
        List<TurnoCaja> historial = turnoCajaService.listarHistorial().stream()
                .map(t -> vistaSegunRol(t, authentication))
                .toList();
        return ResponseEntity.ok(historial);
    }

    private boolean esAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    private Usuario usuarioActual(Authentication authentication) {
        return usuarioRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + authentication.getName()));
    }

    // Copia no administrada del turno sin los totales del sistema (no modifica la entidad persistida).
    // Se aplica solo a turnos ABIERTOS y a usuarios que no son Administrador.
    private TurnoCaja vistaSegunRol(TurnoCaja t, Authentication authentication) {
        if (esAdmin(authentication) || !"ABIERTO".equalsIgnoreCase(t.getEstado())) {
            return t;
        }
        TurnoCaja vista = new TurnoCaja();
        vista.setId(t.getId());
        vista.setUsuario(t.getUsuario());
        vista.setCashRegister(t.getCashRegister());
        vista.setFechaApertura(t.getFechaApertura());
        vista.setFondoInicial(t.getFondoInicial());
        vista.setEstado(t.getEstado());
        vista.setTotalEfectivoSistema(null);
        vista.setTotalYapeSistema(null);
        vista.setTotalTarjetaSistema(null);
        return vista;
    }

    // 3b. Cuentas sin cobrar antes de cerrar turno (mesas con comanda activa y ventas rápidas pendientes)
    @GetMapping("/resumen-pendientes")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO')")
    public ResponseEntity<ResumenPendientesCajaDTO> resumenPendientes() {
        return ResponseEntity.ok(turnoCajaService.obtenerResumenPendientes());
    }

    @GetMapping("/opening-checklist")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'HOST')")
    public OpeningChecklist openingChecklist(@RequestParam @Positive Integer cashRegisterId, Authentication authentication) {
        return turnoCajaService.openingChecklist(cashRegisterId, usuarioActual(authentication));
    }

    // 4. Apertura de turno en una caja libre con fondo inicial en sencillo
    @PostMapping("/abrir")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'HOST')")
    public ResponseEntity<TurnoCaja> abrirTurno(
            @Valid @RequestBody AperturaCajaRequest req,
            Authentication authentication) {
        TurnoCaja turno = turnoCajaService.abrirTurno(usuarioActual(authentication), req);
        return ResponseEntity.status(HttpStatus.CREATED).body(vistaSegunRol(turno, authentication));
    }

    // 5. Cierre del turno propio con arqueo ciego (el Administrador puede indicar shiftId de otro cajero)
    @PostMapping("/cerrar")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAJERO', 'HOST')")
    public ResponseEntity<TurnoCaja> cerrarTurno(@Valid @RequestBody CierreCajaRequest req, Authentication authentication) {
        TurnoCaja cerrado = turnoCajaService.cerrarTurnoConArqueoCiego(usuarioActual(authentication), esAdmin(authentication), req);
        return ResponseEntity.ok(cerrado);
    }
}
