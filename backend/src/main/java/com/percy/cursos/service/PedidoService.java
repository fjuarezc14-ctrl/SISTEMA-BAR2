package com.percy.cursos.service;

import com.percy.cursos.security.PinLookup;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.AnularItemRequest;
import com.percy.cursos.dto.CrearPedidoRequest;
import com.percy.cursos.dto.ItemPedidoRequest;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.exception.TooManyAttemptsException;
import com.percy.cursos.security.LoginAttemptService;
import com.percy.cursos.model.Anulacion;
import com.percy.cursos.model.DetallePedido;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.AnulacionRepository;
import com.percy.cursos.repository.DetallePedidoRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.PedidoRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.TableSessionRepository;
import com.percy.cursos.repository.UsuarioRepository;

@Service
@Transactional
public class PedidoService {

    private final PinLookup pins;
    private final PedidoRepository pedidoRepository;
    private final DetallePedidoRepository detallePedidoRepository;
    private final MesaRepository mesaRepository;
    private final ProductoRepository productoRepository;
    private final UsuarioRepository usuarioRepository;
    private final LoginAttemptService loginAttempts;
    private final AnulacionRepository anulacionRepository;
    private final TableSessionRepository tableSessionRepository;

    public PedidoService(
            PedidoRepository pedidoRepository,
            DetallePedidoRepository detallePedidoRepository,
            MesaRepository mesaRepository,
            ProductoRepository productoRepository,
            UsuarioRepository usuarioRepository,
            LoginAttemptService loginAttempts,
            AnulacionRepository anulacionRepository,
            TableSessionRepository tableSessionRepository, PinLookup pins) {
        this.pins = pins;
        this.loginAttempts = loginAttempts;
        this.anulacionRepository = anulacionRepository;
        this.pedidoRepository = pedidoRepository;
        this.detallePedidoRepository = detallePedidoRepository;
        this.mesaRepository = mesaRepository;
        this.productoRepository = productoRepository;
        this.usuarioRepository = usuarioRepository;
        this.tableSessionRepository = tableSessionRepository;
    }

    @Transactional(readOnly = true)
    public List<Pedido> listarTodos() {
        return pedidoRepository.findAll();
    }

    @Transactional(readOnly = true)
    public Pedido obtenerPorId(Integer id) {
        return pedidoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido no encontrado con ID: " + id));
    }

    @Transactional(readOnly = true)
    public Pedido obtenerComandaActivaPorMesa(Integer mesaId) {
        return pedidoRepository.findActivoPorMesa(mesaId)
                .orElseThrow(() -> new ResourceNotFoundException("No hay comanda activa para la mesa ID: " + mesaId));
    }

    @Transactional(readOnly = true)
    public List<DetallePedido> obtenerColaBarraFifo() {
        return detallePedidoRepository.findColaBarraFifo();
    }

    @Transactional(readOnly = true)
    public List<Pedido> listarVentasRapidasPendientes() {
        return pedidoRepository.findVentasRapidasPendientes();
    }

    public Pedido registrarComanda(CrearPedidoRequest req, Usuario usuario) {
        Pedido pedido;

        if (req.getMesaId() != null) {
            mesaRepository.lockForReservation(req.getMesaId());
            Mesa mesa = mesaRepository.findById(req.getMesaId())
                    .orElseThrow(() -> new ResourceNotFoundException("Mesa no encontrada con ID: " + req.getMesaId()));

            pedido = pedidoRepository.findActivoPorMesa(mesa.getId()).orElse(null);

            if (pedido != null) WaiterOwnership.requireOrder(usuario, pedido);
            if ("ROLE_MESERO".equals(usuario.getRol())) {
                var session = tableSessionRepository.findCurrentByMesaId(mesa.getId());
                session.map(s -> s.getAssignedWaiter()).ifPresent(owner -> WaiterOwnership.require(usuario, owner.getId()));
                if (session.isEmpty() && pedido == null && mesa.getOpenedByWaiterId() != null) {
                    WaiterOwnership.require(usuario, mesa.getOpenedByWaiterId());
                }
            }
            if (pedido == null) {
                pedido = new Pedido();
                pedido.setMesa(mesa);
                pedido.setTableSession(tableSessionRepository.findCurrentByMesaId(mesa.getId()).orElse(null));
                pedido.setUsuario(usuario);
                pedido.setTipoPedido("MESA");
                pedido.setEstado("PENDIENTE");
                pedido.setNumeroComensales(req.getNumeroComensales() != null ? req.getNumeroComensales() : 1);
                pedido.setFechaHoraApertura(LocalDateTime.now());

                if ("ROLE_MESERO".equals(usuario.getRol())) mesa.setOpenedByWaiterId(usuario.getId());
                mesa.setEstado("OCUPADA");
                mesaRepository.save(mesa);
            } else if ("PIDIENDO_CUENTA".equalsIgnoreCase(mesa.getEstado())) {
                // Nueva ronda tras pedir la cuenta: la pre-cuenta quedó desactualizada, la mesa vuelve a OCUPADA
                mesa.setEstado("OCUPADA");
                mesaRepository.save(mesa);
            }
        } else {
            pedido = new Pedido();
            pedido.setMesa(null);
            pedido.setUsuario(usuario);
            pedido.setTipoPedido("VENTA_RAPIDA");
            pedido.setEstado("PENDIENTE");
            pedido.setNumeroComensales(1);
            pedido.setFechaHoraApertura(LocalDateTime.now());
            // Pedido sin mesa: referencia del cliente para KDS y Caja (en blanco queda null)
            pedido.setReferenciaCliente(limpiarTexto(req.getReferenciaCliente()));
        }

        for (ItemPedidoRequest itemReq : req.getItems()) {
            Producto producto = productoRepository.findById(itemReq.getProductoId())
                    .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado con ID: " + itemReq.getProductoId()));

            if (!Boolean.TRUE.equals(producto.getDisponible())) {
                throw new ConflictException("El producto '" + producto.getNombre() + "' está marcado como agotado en barra");
            }
            if (producto.getStockActual() < itemReq.getCantidad()) {
                throw new ConflictException("Stock insuficiente para '" + producto.getNombre() + "'. Stock actual: " + producto.getStockActual());
            }

            producto.setStockActual(producto.getStockActual() - itemReq.getCantidad());
            if (producto.getStockActual() == 0) {
                producto.setDisponible(false);
            }
            productoRepository.save(producto);

            BigDecimal precioUnit = producto.getPrecioVenta();
            BigDecimal subtotal = precioUnit.multiply(BigDecimal.valueOf(itemReq.getCantidad()));

            DetallePedido detalle = new DetallePedido();
            detalle.setProducto(producto);
            detalle.setCantidad(itemReq.getCantidad());
            detalle.setPrecioUnitario(precioUnit);
            detalle.setSubtotal(subtotal);
            detalle.setNotasPreparacion(itemReq.getNotasPreparacion());
            detalle.setEstadoPreparacion("PENDIENTE");
            detalle.setFechaHoraEnvio(LocalDateTime.now());

            pedido.addDetalle(detalle);
        }

        // Una comanda LISTO que recibe otra ronda vuelve a estar en preparación
        sincronizarEstadoPedido(pedido);
        return pedidoRepository.save(pedido);
    }

    private static final Set<String> ESTADOS_PREPARACION = Set.of("PENDIENTE", "EN_PREPARACION", "LISTO", "RECOGIDO", "ENTREGADO");
    private static final Set<String> LISTO_O_ENTREGADO = Set.of("LISTO", "RECOGIDO", "ENTREGADO");
    private static final Set<String> AVANZADOS = Set.of("EN_PREPARACION", "LISTO", "RECOGIDO", "ENTREGADO");

    private String limpiarTexto(String texto) {
        return (texto != null && !texto.isBlank()) ? texto.trim() : null;
    }

    // Deriva el estado de la comanda del avance de sus ítems (no toca comandas PAGADO/ANULADO ni QR retenidas):
    // todos ENTREGADO -> ENTREGADO; todos LISTO/ENTREGADO -> LISTO; alguno avanzado -> EN_PREPARACION; si no -> PENDIENTE
    public static void sincronizarEstadoPedido(Pedido pedido) {
        if (pedido == null
                || "PAGADO".equalsIgnoreCase(pedido.getEstado())
                || "ANULADO".equalsIgnoreCase(pedido.getEstado())
                || (pedido.getEstado() != null && pedido.getEstado().startsWith("AWAITING_"))) {
            return;
        }
        List<DetallePedido> detalles = pedido.getDetalles();
        boolean hayItems = !detalles.isEmpty();
        if (hayItems && detalles.stream().allMatch(d -> "ENTREGADO".equals(d.getEstadoPreparacion()))) {
            pedido.setEstado("ENTREGADO");
        } else if (hayItems && detalles.stream().allMatch(d -> LISTO_O_ENTREGADO.contains(d.getEstadoPreparacion()))) {
            pedido.setEstado("LISTO");
        } else if (detalles.stream().anyMatch(d -> AVANZADOS.contains(d.getEstadoPreparacion()))) {
            pedido.setEstado("EN_PREPARACION");
        } else {
            pedido.setEstado("PENDIENTE");
        }
    }

    private void validarNoAnulado(DetallePedido detalle) {
        Pedido padre = detalle.getPedido();
        if ("ANULADO".equalsIgnoreCase(detalle.getEstadoPreparacion())
                || (padre != null && "ANULADO".equalsIgnoreCase(padre.getEstado()))) {
            throw new ConflictException("No se puede modificar un ítem anulado o de una comanda anulada");
        }
    }

    public DetallePedido cambiarEstadoPreparacion(Integer detalleId, String nuevoEstado) {
        DetallePedido detalle = detallePedidoRepository.findById(detalleId)
                .orElseThrow(() -> new ResourceNotFoundException("Ítem de pedido no encontrado con ID: " + detalleId));

        if (nuevoEstado == null || !ESTADOS_PREPARACION.contains(nuevoEstado)) {
            throw new ConflictException("Estado de preparación no válido: " + nuevoEstado);
        }
        validarNoAnulado(detalle);
        if ("HOLD".equalsIgnoreCase(detalle.getEstadoPreparacion())) {
            throw new ConflictException("Este ítem QR está retenido hasta verificar el voucher o cobrar el efectivo en mesa");
        }
        String actual = detalle.getEstadoPreparacion();
        if (nuevoEstado.equals(actual)) return detalle;
        if ("ENTREGADO".equals(nuevoEstado)) return entregar(detalle);
        boolean iniciaPreparacion = "PENDIENTE".equals(actual) && "EN_PREPARACION".equals(nuevoEstado)
                && detalle.getRequiresPreparation();
        boolean quedaListo = "LISTO".equals(nuevoEstado) && ("EN_PREPARACION".equals(actual)
                || ("PENDIENTE".equals(actual) && !detalle.getRequiresPreparation()));
        if (!iniciaPreparacion && !quedaListo) {
            throw new ConflictException("No se puede cambiar el ítem de " + actual + " a " + nuevoEstado);
        }
        detalle.setEstadoPreparacion(nuevoEstado);
        DetallePedido guardado = detallePedidoRepository.save(detalle);

        // Sincroniza el estado del pedido padre con el avance de sus ítems en barra
        Pedido padre = detalle.getPedido();
        if (padre != null && !"PAGADO".equalsIgnoreCase(padre.getEstado()) && !"ANULADO".equalsIgnoreCase(padre.getEstado())) {
            sincronizarEstadoPedido(padre);
            pedidoRepository.save(padre);
        }
        return guardado;
    }

    // Despacho de un ítem en barra: LISTO -> RECOGIDO (sale de la pantalla de Barra KDS y pasa a "Por entregar en mesa")
    public DetallePedido marcarRecogido(Integer detalleId, Usuario operator) {
        DetallePedido detalle = detallePedidoRepository.findById(detalleId)
                .orElseThrow(() -> new ResourceNotFoundException("Ítem de pedido no encontrado"));
        WaiterOwnership.requireOrder(operator, detalle.getPedido());
        if ("RECOGIDO".equals(detalle.getEstadoPreparacion()) || "ENTREGADO".equals(detalle.getEstadoPreparacion())) {
            return detalle;
        }
        validarNoAnulado(detalle);
        boolean despachoDirecto = "PENDIENTE".equals(detalle.getEstadoPreparacion()) && !detalle.getRequiresPreparation();
        if (!despachoDirecto && !"LISTO".equals(detalle.getEstadoPreparacion())) {
            throw new ConflictException("Solo se pueden recoger ítems que ya estén marcados como LISTO en barra/cocina");
        }
        detalle.setEstadoPreparacion("RECOGIDO");
        DetallePedido guardado = detallePedidoRepository.save(detalle);

        Pedido padre = detalle.getPedido();
        if (padre != null) {
            sincronizarEstadoPedido(padre);
            pedidoRepository.save(padre);
        }
        return guardado;
    }

    // Despacho de un ítem al cliente: RECOGIDO o LISTO -> ENTREGADO (sale de la cola activa). Idempotente si ya estaba ENTREGADO.
    public DetallePedido marcarEntregado(Integer detalleId, Usuario operator) {
        DetallePedido detalle = detallePedidoRepository.findById(detalleId)
                .orElseThrow(() -> new ResourceNotFoundException("Ítem de pedido no encontrado"));
        WaiterOwnership.requireOrder(operator, detalle.getPedido());
        return entregar(detalle);
    }

    private DetallePedido entregar(DetallePedido detalle) {
        if ("ENTREGADO".equals(detalle.getEstadoPreparacion())) {
            return detalle; // doble toque desde la tablet: no es un error
        }
        validarNoAnulado(detalle);
        boolean despachoDirecto = "PENDIENTE".equals(detalle.getEstadoPreparacion()) && !detalle.getRequiresPreparation();
        if (!despachoDirecto && !"LISTO".equals(detalle.getEstadoPreparacion()) && !"RECOGIDO".equals(detalle.getEstadoPreparacion())) {
            throw new ConflictException("Solo se pueden entregar ítems que estén LISTO o RECOGIDO");
        }
        detalle.setEstadoPreparacion("ENTREGADO");
        DetallePedido guardado = detallePedidoRepository.save(detalle);

        Pedido padre = detalle.getPedido();
        if (padre != null) {
            sincronizarEstadoPedido(padre);
            pedidoRepository.save(padre);
        }
        return guardado;
    }

    // Entrega en bloque de todos los ítems LISTO o RECOGIDO de una comanda
    public Pedido entregarTodosListos(Integer pedidoId, Usuario operator) {
        Pedido pedido = obtenerPorId(pedidoId);
        WaiterOwnership.requireOrder(operator, pedido);
        if ("ANULADO".equalsIgnoreCase(pedido.getEstado())) {
            throw new ConflictException("No se puede entregar una comanda anulada");
        }
        int entregados = 0;
        for (DetallePedido d : pedido.getDetalles()) {
            if ("LISTO".equals(d.getEstadoPreparacion()) || "RECOGIDO".equals(d.getEstadoPreparacion())) {
                d.setEstadoPreparacion("ENTREGADO");
                entregados++;
            }
        }
        if (entregados == 0) {
            throw new ConflictException("No hay ítems listos o recogidos pendientes de entrega en esta comanda");
        }
        sincronizarEstadoPedido(pedido);
        return pedidoRepository.save(pedido);
    }

    @Transactional(readOnly = true)
    public List<DetallePedido> listarColaServicioMesas() {
        return detallePedidoRepository.findColaServicioMesas();
    }

    public List<DetallePedido> recogerListosPorMesa(Integer mesaId, Usuario operator) {
        List<DetallePedido> listos = detallePedidoRepository.findPorMesaYEstado(mesaId, "LISTO");
        if (listos.isEmpty()) {
            throw new ConflictException("No hay ítems listos para recoger en esta mesa");
        }
        for (DetallePedido d : listos) {
            WaiterOwnership.requireOrder(operator, d.getPedido());
        }
        for (DetallePedido d : listos) {
            d.setEstadoPreparacion("RECOGIDO");
        }
        return detallePedidoRepository.saveAll(listos);
    }

    public List<DetallePedido> entregarRecogidosPorMesa(Integer mesaId, Usuario operator) {
        List<DetallePedido> recogidos = detallePedidoRepository.findPorMesaYEstado(mesaId, "RECOGIDO");
        if (recogidos.isEmpty()) {
            throw new ConflictException("No hay ítems recogidos pendientes de entrega en esta mesa");
        }
        for (DetallePedido d : recogidos) {
            WaiterOwnership.requireOrder(operator, d.getPedido());
        }
        for (DetallePedido d : recogidos) {
            d.setEstadoPreparacion("ENTREGADO");
            Pedido padre = d.getPedido();
            if (padre != null && pedidoRepository != null) {
                sincronizarEstadoPedido(padre);
                pedidoRepository.save(padre);
            }
        }
        return detallePedidoRepository.saveAll(recogidos);
    }

    // Comandas activas (sin pagar ni anular) de todas las mesas en una sola consulta (evita N+1 desde /mesas)
    @Transactional(readOnly = true)
    public List<Pedido> listarActivosEnMesas() {
        return pedidoRepository.findActivosEnMesas();
    }

    // Valida el PIN de supervisor con límite de intentos por usuario solicitante (evita fuerza bruta de 10.000 PINes).
    // Todos los fallos devuelven el mismo mensaje para no revelar a qué empleado pertenece un PIN.
    // Valida el PIN de un Administrador activo con bloqueo por intentos (también lo usa la anulación de ventas)
    public Usuario validarPinAdmin(String pin, String solicitante) {
        String clave = "pin_admin_" + solicitante;
        if (loginAttempts.estaBloqueado(clave)) {
            throw new TooManyAttemptsException("Demasiados PIN de administrador incorrectos. Intenta de nuevo más tarde");
        }
        Usuario admin = pin != null && pin.matches("[0-9]{4}")
                ? usuarioRepository.findByPinDigest(pins.digest(pin)).orElse(null) : null;
        boolean valido = admin != null
                && "ROLE_ADMIN".equalsIgnoreCase(admin.getRol())
                && Boolean.TRUE.equals(admin.getActivo());
        if (!valido) {
            loginAttempts.registrarFallo(clave);
            throw new BadCredentialsException("PIN de administrador incorrecto");
        }
        loginAttempts.registrarExito(clave);
        return admin;
    }

    public Usuario usuarioSolicitante(String username) {
        return usuarioRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario autenticado no encontrado: " + username));
    }

    public void anularItem(Integer detalleId, AnularItemRequest req, String solicitante) {
        Usuario admin = validarPinAdmin(req.getPinAdmin(), solicitante);

        DetallePedido detalle = detallePedidoRepository.findById(detalleId)
                .orElseThrow(() -> new ResourceNotFoundException("Ítem no encontrado con ID: " + detalleId));

        Pedido pedido = detalle.getPedido();
        if ("HOLD".equalsIgnoreCase(detalle.getEstadoPreparacion())) {
            throw new ConflictException("Gestiona el rechazo de este pedido en el panel de pedidos QR");
        }
        ensureManualCancellationAllowed(pedido);
        WaiterOwnership.requireOrder(usuarioSolicitante(solicitante), pedido);
        if ("PAGADO".equalsIgnoreCase(pedido.getEstado()) || "ANULADO".equalsIgnoreCase(pedido.getEstado())) {
            throw new ConflictException("No se puede anular un ítem de una comanda " + pedido.getEstado());
        }

        Producto producto = detalle.getProducto();
        producto.setStockActual(producto.getStockActual() + detalle.getCantidad());
        if (producto.getStockActual() > 0) {
            producto.setDisponible(true);
        }
        productoRepository.save(producto);

        // Bitácora: el ítem se elimina de la comanda, así que aquí queda el motivo, el monto y quién autorizó
        anulacionRepository.save(new Anulacion("ITEM", pedido.getId(), producto, detalle.getCantidad(),
                detalle.getSubtotal(), req.getMotivo().trim(), admin, usuarioSolicitante(solicitante)));

        detalle.setEstadoPreparacion("ANULADO");
        pedido.removeDetalle(detalle);
        sincronizarEstadoPedido(pedido);
        if (pedido.getDetalles().isEmpty()) {
            pedido.setEstado("ANULADO");
            if (pedido.getMesa() != null && tableSessionRepository.findCurrentByMesaId(pedido.getMesa().getId()).isEmpty()) {
                Mesa mesaVacia = pedido.getMesa();
                mesaVacia.setEstado("LIBRE");
                mesaRepository.save(mesaVacia);
            }
        }
        pedidoRepository.save(pedido);
    }

    public void cancelarComandaCompleta(Integer pedidoId, AnularItemRequest req, String solicitante) {
        Usuario admin = validarPinAdmin(req.getPinAdmin(), solicitante);

        Pedido pedido = obtenerPorId(pedidoId);
        ensureManualCancellationAllowed(pedido);
        WaiterOwnership.requireOrder(usuarioSolicitante(solicitante), pedido);
        if ("PAGADO".equalsIgnoreCase(pedido.getEstado())) {
            throw new ConflictException("No se puede cancelar una comanda que ya fue pagada");
        }
        // Evita devolver stock dos veces y liberar una mesa que ya tiene otra comanda activa
        if ("ANULADO".equalsIgnoreCase(pedido.getEstado())) {
            throw new ConflictException("Esta comanda ya fue cancelada anteriormente");
        }

        // Restaurar stock de todos los ítems ordenados y marcarlos como ANULADO en barra
        for (DetallePedido dp : pedido.getDetalles()) {
            dp.setEstadoPreparacion("ANULADO");
            Producto p = dp.getProducto();
            p.setStockActual(p.getStockActual() + dp.getCantidad());
            if (p.getStockActual() > 0) p.setDisponible(true);
            productoRepository.save(p);
        }

        anulacionRepository.save(new Anulacion("COMANDA", pedido.getId(), null, null,
                pedido.getTotalAcumulado(), req.getMotivo().trim(), admin, usuarioSolicitante(solicitante)));

        pedido.setEstado("ANULADO");
        pedidoRepository.save(pedido);

        // Liberar la mesa físicamente solo si no tiene una sesión QR activa
        if (pedido.getMesa() != null && tableSessionRepository.findCurrentByMesaId(pedido.getMesa().getId()).isEmpty()) {
            Mesa mesa = pedido.getMesa();
            mesa.setEstado("LIBRE");
            mesaRepository.save(mesa);
        }
    }

    private void ensureManualCancellationAllowed(Pedido order) {
        if ("QR_TABLE".equals(order.getOrderSource()) && !"PAGADO".equals(order.getEstado())) {
            throw new ConflictException("Gestiona el rechazo de este pedido en el panel de pedidos QR");
        }
    }
}
