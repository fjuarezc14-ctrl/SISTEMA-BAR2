package com.percy.cursos.controller;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.AnularItemRequest;
import com.percy.cursos.dto.CambiarEstadoDetalleRequest;
import com.percy.cursos.dto.CrearPedidoRequest;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.DetallePedido;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.PedidoService;
import com.percy.cursos.service.TurnoCajaService;
import jakarta.validation.Valid;

/**
 * Controlador REST para el ciclo de vida de comandas y pantalla KDS de barra en JaranaBar.
 * Base URL: /api/v1/pedidos
 */
@RestController
@RequestMapping("/api/v1/pedidos")
@PreAuthorize("hasAnyRole('ADMIN','MESERO','CAJERO','BARTENDER')")
public class PedidoController {

    private final PedidoService pedidoService;
    private final UsuarioRepository usuarioRepository;
    private final TurnoCajaService turnoCajaService;

    public PedidoController(PedidoService pedidoService, UsuarioRepository usuarioRepository, TurnoCajaService turnoCajaService) {
        this.pedidoService = pedidoService;
        this.usuarioRepository = usuarioRepository;
        this.turnoCajaService = turnoCajaService;
    }

    // 1. Listar todas las comandas registradas
    @GetMapping
    public ResponseEntity<List<Pedido>> listarTodos() {
        return ResponseEntity.ok(pedidoService.listarTodos());
    }

    // 2. Obtener una comanda puntual por ID con su detalle de tragos
    @GetMapping("/{id}")
    public ResponseEntity<Pedido> obtenerPorId(@PathVariable Integer id) {
        return ResponseEntity.ok(pedidoService.obtenerPorId(id));
    }

    // 3. Obtener comanda activa de una mesa (para sumar más rondas o pedir cuenta)
    @GetMapping("/mesa/{mesaId}/activa")
    public ResponseEntity<Pedido> obtenerComandaActivaPorMesa(@PathVariable Integer mesaId) {
        return ResponseEntity.ok(pedidoService.obtenerComandaActivaPorMesa(mesaId));
    }

    // 4. Cola FIFO en tiempo real para la pantalla KDS del Bartender
    @GetMapping("/barra/fifo")
    @PreAuthorize("hasAnyRole('ADMIN', 'BARTENDER')")
    public ResponseEntity<List<DetallePedido>> obtenerColaBarraFifo() {
        return ResponseEntity.ok(pedidoService.obtenerColaBarraFifo());
    }

    // 4b. Ventas rápidas (sin mesa) pendientes de cobro en Caja
    @GetMapping("/ventas-rapidas/pendientes")
    public ResponseEntity<List<Pedido>> listarVentasRapidasPendientes() {
        return ResponseEntity.ok(pedidoService.listarVentasRapidasPendientes());
    }

    // 4c. Comandas activas de todas las mesas en una sola llamada (panel de salón en vivo)
    @GetMapping("/mesas/activos")
    public ResponseEntity<List<Pedido>> listarActivosEnMesas() {
        return ResponseEntity.ok(pedidoService.listarActivosEnMesas());
    }




    // 4d. Cola de servicio en vivo para el Tablero Kanban de meseros
    @GetMapping("/servicio/cola")
    public ResponseEntity<List<DetallePedido>> listarColaServicioMesas() {
        return ResponseEntity.ok(pedidoService.listarColaServicioMesas());
    }

    // 6a. Recoger un ítem LISTO en barra (LISTO -> RECOGIDO, sale del KDS de barra)
    @PatchMapping("/detalles/{detalleId}/recoger")
    @PreAuthorize("hasAnyRole('MESERO', 'BARTENDER', 'ADMIN')")
    public ResponseEntity<DetallePedido> marcarRecogido(@PathVariable Integer detalleId, Authentication authentication) {
        return ResponseEntity.ok(pedidoService.marcarRecogido(detalleId, pedidoService.usuarioSolicitante(authentication.getName())));
    }

    // 6a-bis. Recoger en bloque todos los ítems LISTO de una mesa
    @PatchMapping("/mesa/{mesaId}/recoger-listos")
    @PreAuthorize("hasAnyRole('MESERO', 'BARTENDER', 'ADMIN')")
    public ResponseEntity<List<DetallePedido>> recogerListosPorMesa(@PathVariable Integer mesaId, Authentication authentication) {
        return ResponseEntity.ok(pedidoService.recogerListosPorMesa(mesaId, pedidoService.usuarioSolicitante(authentication.getName())));
    }

    // 6b. Despachar un ítem al cliente (RECOGIDO/LISTO -> ENTREGADO)
    @PatchMapping("/detalles/{detalleId}/entregar")
    @PreAuthorize("hasAnyRole('MESERO', 'BARTENDER', 'ADMIN')")
    public ResponseEntity<DetallePedido> marcarEntregado(@PathVariable Integer detalleId, Authentication authentication) {
        return ResponseEntity.ok(pedidoService.marcarEntregado(detalleId, pedidoService.usuarioSolicitante(authentication.getName())));
    }

    // 6c. Entregar en bloque todos los ítems LISTO/RECOGIDO de una comanda
    @PatchMapping("/{pedidoId}/entregar-listos")
    @PreAuthorize("hasAnyRole('MESERO', 'BARTENDER', 'ADMIN')")
    public ResponseEntity<Pedido> entregarTodosListos(@PathVariable Integer pedidoId, Authentication authentication) {
        return ResponseEntity.ok(pedidoService.entregarTodosListos(pedidoId, pedidoService.usuarioSolicitante(authentication.getName())));
    }

    // 6d. Entregar en bloque todos los ítems RECOGIDO de una mesa
    @PatchMapping("/mesa/{mesaId}/entregar-recogidos")
    @PreAuthorize("hasAnyRole('MESERO', 'BARTENDER', 'ADMIN')")
    public ResponseEntity<List<DetallePedido>> entregarRecogidosPorMesa(@PathVariable Integer mesaId, Authentication authentication) {
        return ResponseEntity.ok(pedidoService.entregarRecogidosPorMesa(mesaId, pedidoService.usuarioSolicitante(authentication.getName())));
    }

    // 5. Registrar comanda (en mesa o venta rápida en barra)
    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'MESERO', 'CAJERO')")
    public ResponseEntity<Pedido> registrarComanda(
            @Valid @RequestBody CrearPedidoRequest req,
            Authentication authentication) {
        Usuario usuario = usuarioRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado: " + authentication.getName()));
        if (!turnoCajaService.isOperationOpenFor(usuario)) {
            throw new ConflictException("La caja está cerrada. Pide al cajero abrir turno antes de tomar pedidos.");
        }

        Pedido pedido = pedidoService.registrarComanda(req, usuario);
        return ResponseEntity.status(HttpStatus.CREATED).body(pedido);
    }

    // 6. Cambiar estado de preparación del trago en el KDS (PENDIENTE -> EN_PREPARACION -> LISTO)
    @PatchMapping("/detalles/{detalleId}/estado")
    @PreAuthorize("hasAnyRole('BARTENDER', 'ADMIN')")
    public ResponseEntity<DetallePedido> cambiarEstadoPreparacion(
            @PathVariable Integer detalleId,
            @Valid @RequestBody CambiarEstadoDetalleRequest req) {
        DetallePedido detalle = pedidoService.cambiarEstadoPreparacion(detalleId, req.getEstadoPreparacion());
        return ResponseEntity.ok(detalle);
    }

    // 7. Anulación de un ítem individual de la comanda (requiere PIN de Administrador)
    @PostMapping("/detalles/{detalleId}/anular")
    @PreAuthorize("hasAnyRole('ADMIN', 'MESERO', 'CAJERO')")
    public ResponseEntity<Void> anularItem(
            @PathVariable Integer detalleId,
            @Valid @RequestBody AnularItemRequest req,
            Authentication authentication) {
        pedidoService.anularItem(detalleId, req, authentication.getName());
        return ResponseEntity.ok().build();
    }

    // 8. Cancelación completa de la comanda y liberación de mesa (requiere PIN de Administrador)
    @PostMapping("/{id}/cancelar")
    @PreAuthorize("hasAnyRole('ADMIN', 'MESERO', 'CAJERO')")
    public ResponseEntity<Void> cancelarComandaCompleta(
            @PathVariable Integer id,
            @Valid @RequestBody AnularItemRequest req,
            Authentication authentication) {
        pedidoService.cancelarComandaCompleta(id, req, authentication.getName());
        return ResponseEntity.ok().build();
    }
}
