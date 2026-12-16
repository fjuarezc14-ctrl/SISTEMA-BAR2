package com.percy.cursos.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.MesaDTO;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.DetallePedido;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.TableSessionStatus;
import com.percy.cursos.model.TableSession;
import com.percy.cursos.repository.DetallePedidoRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.PedidoRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.TableSessionRepository;
import com.percy.cursos.util.InputSanitizer;

@Service
@Transactional
public class MesaService {

    private static final Logger log = LoggerFactory.getLogger(MesaService.class);
    private static final Set<String> VALID_STATES = Set.of("LIBRE", "OCUPADA", "PIDIENDO_CUENTA");

    private final MesaRepository mesaRepository;
    private final PedidoRepository pedidoRepository;
    private final DetallePedidoRepository detallePedidoRepository;
    private final TableSessionRepository tableSessionRepository;
    private final QrOrderPaymentRepository qrOrderPaymentRepository;

    public MesaService(
            MesaRepository mesaRepository,
            PedidoRepository pedidoRepository,
            DetallePedidoRepository detallePedidoRepository,
            TableSessionRepository tableSessionRepository,
            QrOrderPaymentRepository qrOrderPaymentRepository) {
        this.mesaRepository = mesaRepository;
        this.pedidoRepository = pedidoRepository;
        this.detallePedidoRepository = detallePedidoRepository;
        this.tableSessionRepository = tableSessionRepository;
        this.qrOrderPaymentRepository = qrOrderPaymentRepository;
    }

    @Transactional(readOnly = true)
    public List<Mesa> listarTodas() {
        return mesaRepository.findAllByOrderByNumeroMesaAsc();
    }

    @Transactional(readOnly = true)
    public List<Mesa> listarPorEstado(String estado) {
        String normalized = estado == null ? "" : estado.trim().toUpperCase();
        if (!VALID_STATES.contains(normalized)) {
            throw new BadRequestException("Estado de mesa inválido: " + estado);
        }
        return mesaRepository.findByEstado(normalized);
    }

    @Transactional(readOnly = true)
    public Mesa obtenerPorId(Integer id) {
        return mesaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Mesa no encontrada con ID: " + id));
    }

    public Mesa crear(MesaDTO dto) {
        String numeroMesa = cleanRequiredTableNumber(dto.getNumeroMesa());
        if (mesaRepository.existsByNumeroMesa(numeroMesa)) {
            throw new ConflictException("Ya existe una mesa registrada como: " + numeroMesa);
        }

        Mesa mesa = new Mesa();
        mesa.setNumeroMesa(numeroMesa);
        mesa.setCapacidad(dto.getCapacidad());
        mesa.setCapacidadMaxima(resolveMaxCapacity(dto.getCapacidad(), dto.getCapacidadMaxima()));
        mesa.setZoneName(cleanZoneName(dto.getZoneName()));
        mesa.setReservable(dto.getReservable() != null ? dto.getReservable() : Boolean.TRUE);
        mesa.setEstado("LIBRE");

        Mesa saved = mesaRepository.save(mesa);
        log.info("event=mesa_created id={} numeroMesa={} zone={}",
                saved != null ? saved.getId() : mesa.getId(), mesa.getNumeroMesa(), mesa.getZoneName());
        return saved;
    }

    public Mesa actualizar(Integer id, MesaDTO dto) {
        Mesa mesa = obtenerPorId(id);
        String numeroMesa = cleanRequiredTableNumber(dto.getNumeroMesa());

        if (!mesa.getNumeroMesa().equals(numeroMesa) && mesaRepository.existsByNumeroMesa(numeroMesa)) {
            throw new ConflictException("Ya existe una mesa registrada como: " + numeroMesa);
        }

        mesa.setNumeroMesa(numeroMesa);
        mesa.setCapacidad(dto.getCapacidad());
        mesa.setCapacidadMaxima(resolveMaxCapacity(dto.getCapacidad(), dto.getCapacidadMaxima()));
        if (dto.getZoneName() != null) {
            mesa.setZoneName(cleanZoneName(dto.getZoneName()));
        }
        if (dto.getReservable() != null) {
            mesa.setReservable(dto.getReservable());
        }
        // El estado no se sobreescribe desde PUT /mesas/{id}; solo transiciona por abrir, solicitar-cuenta o liberar

        Mesa saved = mesaRepository.save(mesa);
        log.info("event=mesa_updated id={} numeroMesa={} zone={}",
                saved != null ? saved.getId() : mesa.getId(), mesa.getNumeroMesa(), mesa.getZoneName());
        return saved;
    }

    private Integer resolveMaxCapacity(Integer capacidad, Integer capacidadMaxima) {
        if (capacidadMaxima == null) {
            return capacidad;
        }
        if (capacidad != null && capacidadMaxima < capacidad) {
            throw new BadRequestException("El aforo máximo no puede ser menor a la capacidad sentados");
        }
        return capacidadMaxima;
    }

    private String cleanRequiredTableNumber(String raw) {
        String cleaned = InputSanitizer.cleanText(raw);
        if (cleaned == null) {
            throw new BadRequestException("El identificador de mesa es obligatorio");
        }
        return cleaned.length() > 30 ? cleaned.substring(0, 30) : cleaned;
    }

    private String cleanZoneName(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.length() > 50 ? trimmed.substring(0, 50) : trimmed;
    }

    public void eliminar(Integer id) {
        Mesa mesa = obtenerPorId(id);
        if (!"LIBRE".equalsIgnoreCase(mesa.getEstado())) {
            throw new ConflictException("No se puede eliminar una mesa que está " + mesa.getEstado());
        }
        if (pedidoRepository.findActivoPorMesa(id).isPresent()) {
            throw new ConflictException("No se puede eliminar una mesa con pedidos activos");
        }
        // Conservar la mesa cuando tiene pedidos o ventas históricas
        if (pedidoRepository.existsByMesaId(id)) {
            throw new ConflictException("No se puede eliminar la " + mesa.getNumeroMesa()
                    + " porque tiene comandas en el historial; puedes renombrarla o dejarla sin uso");
        }
        mesaRepository.delete(mesa);
        log.info("event=mesa_deleted id={} numeroMesa={}", id, mesa.getNumeroMesa());
    }

    public Mesa cambiarEstado(Integer id, String nuevoEstado) {
        Mesa mesa = obtenerPorId(id);
        mesa.setEstado(nuevoEstado);
        return mesaRepository.save(mesa);
    }

    private void checkTableOwner(Mesa mesa, Usuario operator) {
        if (!"ROLE_MESERO".equals(operator.getRol())) return;
        checkTableOwner(mesa, operator, tableSessionRepository.findCurrentByMesaId(mesa.getId()),
                pedidoRepository.findActivoPorMesa(mesa.getId()));
    }

    private void checkTableOwner(Mesa mesa, Usuario operator, Optional<TableSession> session, Optional<Pedido> order) {
        if (!"ROLE_MESERO".equals(operator.getRol())) return;
        if (session.isPresent() && (session.get().getAssignedWaiter() != null || order.isEmpty())) {
            var owner = session.get().getAssignedWaiter();
            WaiterOwnership.require(operator, owner == null ? null : owner.getId());
        }
        order.ifPresent(active -> WaiterOwnership.requireOrder(operator, active));
        if (session.isEmpty() && order.isEmpty() && !"LIBRE".equals(mesa.getEstado())) {
            WaiterOwnership.require(operator, mesa.getOpenedByWaiterId());
        }
    }

    public Mesa abrirMesa(Integer id, Usuario operator) {
        mesaRepository.lockForReservation(id);
        Mesa mesa = obtenerPorId(id);
        if (!"LIBRE".equalsIgnoreCase(mesa.getEstado())) {
            throw new ConflictException("La " + mesa.getNumeroMesa() + " ya se encuentra " + mesa.getEstado());
        }
        mesa.setOpenedByWaiterId("ROLE_MESERO".equals(operator.getRol()) ? operator.getId() : null);
        mesa.setEstado("OCUPADA");
        Mesa saved = mesaRepository.save(mesa);
        log.info("event=mesa_opened id={} numeroMesa={} by={}",
                saved != null ? saved.getId() : mesa.getId(), mesa.getNumeroMesa(), operator.getUsername());
        return saved;
    }

    public Mesa solicitarCuenta(Integer id, Usuario operator) {
        mesaRepository.lockForReservation(id);
        Mesa mesa = obtenerPorId(id);
        checkTableOwner(mesa, operator);
        if ("LIBRE".equalsIgnoreCase(mesa.getEstado())) {
            throw new ConflictException("La " + mesa.getNumeroMesa() + " está libre, no se puede pedir cuenta");
        }
        mesa.setEstado("PIDIENDO_CUENTA");
        return mesaRepository.save(mesa);
    }

    // Liberación manual: se rechaza si la mesa aún tiene una comanda sin pagar o pagos QR sin liquidar
    public Mesa liberarMesa(Integer id, Usuario operator) {
        mesaRepository.lockForReservation(id);
        Mesa mesa = obtenerPorId(id);
        var currentSession = tableSessionRepository.findCurrentByMesaId(id);
        boolean unclaimed = currentSession.filter(s -> s.getAssignedWaiter() == null
                && s.getStatus() == TableSessionStatus.WAITING_WAITER).isPresent();
        var order = pedidoRepository.findActivoPorMesa(id);
        if (!unclaimed || order.isPresent()) checkTableOwner(mesa, operator, currentSession, order);
        if (detallePedidoRepository.existsUndeliveredByMesaId(id)) {
            throw new ConflictException("La mesa tiene ítems pendientes de entrega");
        }
        if (order.isPresent()) {
            throw new ConflictException("La " + mesa.getNumeroMesa()
                    + " tiene una comanda sin cobrar. Cóbrala o cancélala antes de liberar la mesa");
        }
        currentSession.ifPresent(session -> {
            if (qrOrderPaymentRepository.hasPendingSettlementInSession(session.getId())) {
                throw new ConflictException("La " + mesa.getNumeroMesa()
                        + " tiene órdenes QR pendientes de cobro o verificación");
            }
            session.setStatus(TableSessionStatus.CLOSED);
            session.setClosedAt(LocalDateTime.now());
            tableSessionRepository.save(session);
        });
        mesa.setEstado("LIBRE");
        Mesa saved = mesaRepository.save(mesa);
        log.info("event=mesa_freed id={} numeroMesa={} by={}",
                saved != null ? saved.getId() : mesa.getId(), mesa.getNumeroMesa(), operator.getUsername());
        return saved;
    }

    // Liberación interna tras el cobro de una comanda POS (mantiene la mesa ocupada si hay QR o entregas KDS pendientes)
    public Mesa liberarMesaForzado(Integer id, Usuario operator) {
        mesaRepository.lockForReservation(id);
        Mesa mesa = obtenerPorId(id);
        boolean kdsPendiente = detallePedidoRepository.existsUndeliveredByMesaId(id);
        var currentSession = tableSessionRepository.findCurrentByMesaId(id);
        if (currentSession.isPresent()) {
            var session = currentSession.get();
            boolean otraSesion = "ROLE_MESERO".equals(operator.getRol())
                    && (session.getAssignedWaiter() == null || !operator.getId().equals(session.getAssignedWaiter().getId()));
            if (otraSesion || kdsPendiente || qrOrderPaymentRepository.hasPendingSettlementInSession(session.getId())) {
                mesa.setEstado("OCUPADA");
                return mesaRepository.save(mesa);
            }
            session.setStatus(TableSessionStatus.CLOSED);
            session.setClosedAt(LocalDateTime.now());
            tableSessionRepository.save(session);
        } else if (kdsPendiente) {
            mesa.setEstado("OCUPADA");
            return mesaRepository.save(mesa);
        }
        mesa.setEstado("LIBRE");
        return mesaRepository.save(mesa);
    }

    public Mesa toggleQrEnabled(Integer id, boolean enabled) {
        Mesa mesa = obtenerPorId(id);
        mesa.setQrEnabled(enabled);
        Mesa saved = mesaRepository.save(mesa);
        log.info("event=mesa_qr_toggled id={} numeroMesa={} enabled={}",
                saved != null ? saved.getId() : mesa.getId(), mesa.getNumeroMesa(), enabled);
        return saved;
    }

    public Mesa regenerateQrToken(Integer id) {
        Mesa mesa = obtenerPorId(id);
        mesa.setQrToken(UUID.randomUUID().toString());
        Mesa saved = mesaRepository.save(mesa);
        log.info("event=mesa_qr_regenerated id={} numeroMesa={}",
                saved != null ? saved.getId() : mesa.getId(), mesa.getNumeroMesa());
        return saved;
    }

    public void trasladarMesa(Integer mesaOrigenId, Integer mesaDestinoId, Usuario operator) {
        if (mesaOrigenId.equals(mesaDestinoId)) {
            throw new ConflictException("La mesa de origen y destino no pueden ser la misma");
        }

        mesaRepository.lockForReservation(Math.min(mesaOrigenId, mesaDestinoId));
        mesaRepository.lockForReservation(Math.max(mesaOrigenId, mesaDestinoId));
        Mesa mesaOrigen = obtenerPorId(mesaOrigenId);
        Mesa mesaDestino = obtenerPorId(mesaDestinoId);
        checkTableOwner(mesaOrigen, operator);
        checkTableOwner(mesaDestino, operator);

        if ("LIBRE".equalsIgnoreCase(mesaOrigen.getEstado())) {
            throw new ConflictException("La mesa de origen está libre, no hay comanda para trasladar");
        }
        if (!"LIBRE".equalsIgnoreCase(mesaDestino.getEstado())) {
            throw new ConflictException("La mesa de destino " + mesaDestino.getNumeroMesa() + " no está libre");
        }
        if (tableSessionRepository.findCurrentByMesaId(mesaOrigenId).isPresent()
                || tableSessionRepository.findCurrentByMesaId(mesaDestinoId).isPresent()) {
            throw new ConflictException("Alguna de las mesas tiene una sesión QR activa; ciérrala o liquídala antes de trasladar la mesa");
        }

        Pedido pedidoActivo = pedidoRepository.findActivoPorMesa(mesaOrigenId)
                .orElseThrow(() -> new ResourceNotFoundException("No hay comanda activa para la " + mesaOrigen.getNumeroMesa()));

        pedidoActivo.setMesa(mesaDestino);
        pedidoRepository.save(pedidoActivo);

        mesaDestino.setOpenedByWaiterId(mesaOrigen.getOpenedByWaiterId());
        mesaDestino.setEstado(mesaOrigen.getEstado());
        mesaOrigen.setEstado("LIBRE");

        mesaRepository.save(mesaDestino);
        mesaRepository.save(mesaOrigen);
        log.info("event=mesa_transferred origin={} dest={} orderId={} by={}",
                mesaOrigen.getNumeroMesa(), mesaDestino.getNumeroMesa(), pedidoActivo.getId(), operator.getUsername());
    }

    public void fusionarMesas(Integer mesaOrigenId, Integer mesaDestinoId, Usuario operator) {
        if (mesaOrigenId.equals(mesaDestinoId)) {
            throw new ConflictException("No se puede fusionar una mesa consigo misma");
        }

        mesaRepository.lockForReservation(Math.min(mesaOrigenId, mesaDestinoId));
        mesaRepository.lockForReservation(Math.max(mesaOrigenId, mesaDestinoId));
        Mesa mesaOrigen = obtenerPorId(mesaOrigenId);
        Mesa mesaDestino = obtenerPorId(mesaDestinoId);
        checkTableOwner(mesaOrigen, operator);
        checkTableOwner(mesaDestino, operator);

        if ("LIBRE".equalsIgnoreCase(mesaOrigen.getEstado())) {
            throw new ConflictException("La mesa de origen " + mesaOrigen.getNumeroMesa() + " está libre, no tiene consumos para fusionar");
        }
        if ("LIBRE".equalsIgnoreCase(mesaDestino.getEstado())) {
            throw new ConflictException("La mesa de destino " + mesaDestino.getNumeroMesa() + " está libre. Use 'trasladar mesa' si desea mover la cuenta");
        }
        if (tableSessionRepository.findCurrentByMesaId(mesaOrigenId).isPresent()
                || tableSessionRepository.findCurrentByMesaId(mesaDestinoId).isPresent()) {
            throw new ConflictException("Alguna de las mesas tiene una sesión QR activa; ciérrala o liquídala antes de fusionar");
        }

        Pedido pedidoOrigen = pedidoRepository.findActivoPorMesa(mesaOrigenId)
                .orElseThrow(() -> new ResourceNotFoundException("No hay comanda activa para la mesa " + mesaOrigen.getNumeroMesa()));

        Pedido pedidoDestino = pedidoRepository.findActivoPorMesa(mesaDestinoId)
                .orElseThrow(() -> new ResourceNotFoundException("No hay comanda activa para la mesa " + mesaDestino.getNumeroMesa()));

        // Se clonan los ítems hacia la comanda destino (orphanRemoval elimina los originales del pedido origen)
        List<DetallePedido> detallesOrigen = new ArrayList<>(pedidoOrigen.getDetalles());
        for (DetallePedido dp : detallesOrigen) {
            DetallePedido copia = new DetallePedido(dp.getProducto(), dp.getCantidad(), dp.getPrecioUnitario(), dp.getNotasPreparacion());
            copia.setRequiresPreparation(dp.getRequiresPreparation());
            copia.setEstadoPreparacion(dp.getEstadoPreparacion());
            copia.setFechaHoraEnvio(dp.getFechaHoraEnvio());
            pedidoDestino.addDetalle(copia);
        }
        pedidoOrigen.getDetalles().clear();
        pedidoOrigen.recalcularTotal();

        int comensalesOrigen = pedidoOrigen.getNumeroComensales() != null ? pedidoOrigen.getNumeroComensales() : 0;
        int comensalesDestino = pedidoDestino.getNumeroComensales() != null ? pedidoDestino.getNumeroComensales() : 0;
        pedidoDestino.setNumeroComensales(comensalesDestino + comensalesOrigen);
        PedidoService.sincronizarEstadoPedido(pedidoDestino);

        pedidoOrigen.setEstado("ANULADO");
        pedidoRepository.save(pedidoOrigen);
        pedidoRepository.save(pedidoDestino);

        mesaOrigen.setEstado("LIBRE");
        mesaRepository.save(mesaOrigen);
        log.info("event=mesa_merged origin={} dest={} originOrderId={} destOrderId={} by={}",
                mesaOrigen.getNumeroMesa(), mesaDestino.getNumeroMesa(), pedidoOrigen.getId(), pedidoDestino.getId(), operator.getUsername());
    }
}
