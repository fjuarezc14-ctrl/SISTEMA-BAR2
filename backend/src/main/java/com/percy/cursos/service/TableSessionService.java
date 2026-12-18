package com.percy.cursos.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.TableSessionResponse;
import com.percy.cursos.dto.WaiterOptionResponse;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.QrOrderPayment;
import com.percy.cursos.model.QrPaymentStatus;
import com.percy.cursos.model.TableSession;
import com.percy.cursos.model.TableSessionStatus;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.DetallePedidoRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.PedidoRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.TableSessionRepository;
import com.percy.cursos.repository.UsuarioRepository;

/**
 * Gestión de sesiones de atención en mesa: bolsa de mesas esperando mozo,
 * reclamo atómico anti-colisión (@Version), reasignación y cierre al liberar.
 */
@Service
@Transactional
public class TableSessionService {

    private static final Logger log = LoggerFactory.getLogger(TableSessionService.class);

    private final TableSessionRepository tableSessionRepository;
    private final QrOrderPaymentRepository qrOrderPaymentRepository;
    private final PedidoRepository pedidoRepository;
    private final DetallePedidoRepository detalles;
    private final MesaRepository mesaRepository;
    private final UsuarioRepository usuarioRepository;

    public TableSessionService(
            TableSessionRepository tableSessionRepository,
            QrOrderPaymentRepository qrOrderPaymentRepository,
            PedidoRepository pedidoRepository,
            MesaRepository mesaRepository,
            UsuarioRepository usuarioRepository, DetallePedidoRepository detalles) {
        this.detalles = detalles;
        this.tableSessionRepository = tableSessionRepository;
        this.qrOrderPaymentRepository = qrOrderPaymentRepository;
        this.pedidoRepository = pedidoRepository;
        this.mesaRepository = mesaRepository;
        this.usuarioRepository = usuarioRepository;
    }

    @Transactional(readOnly = true)
    public List<TableSessionResponse> listActiveSessions() {
        List<TableSession> sessions = tableSessionRepository.findByStatusInOrderByOpenedAtAsc(
                List.of(TableSessionStatus.WAITING_WAITER, TableSessionStatus.ACTIVE));
        return sessions.stream().map(this::toResponse).toList();
    }

    /**
     * Reclamo atómico de una mesa en espera: el primer mozo que confirma la toma;
     * si otro mozo intenta tomarla al mismo tiempo, @Version o el estado ya ACTIVE lanza 409 Conflict.
     */
    public TableSessionResponse claimSession(Integer sessionId, Usuario waiter) {
        tableSessionRepository.lockForClaim(sessionId);
        TableSession session = tableSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Sesión de mesa no encontrada"));

        if (session.getStatus() == TableSessionStatus.CLOSED) {
            throw new ConflictException("La sesión de esta mesa ya fue cerrada");
        }
        if (session.getAssignedWaiter() != null) {
            if (session.getAssignedWaiter().getId().equals(waiter.getId())) {
                return toResponse(session);
            }
            throw new ConflictException("Esta mesa ya está siendo atendida por "
                    + session.getAssignedWaiter().getNombreCompleto());
        }

        LocalDateTime now = LocalDateTime.now();
        session.setAssignedWaiter(waiter);
        session.setStatus(TableSessionStatus.ACTIVE);
        session.setClaimedAt(now);
        TableSession saved = tableSessionRepository.saveAndFlush(session);

        // Vincular al mozo todas las órdenes QR previas de esta sesión
        List<QrOrderPayment> sessionOrders = qrOrderPaymentRepository.findByTableSessionIdOrderByCreatedAtDesc(saved.getId());
        for (QrOrderPayment qrPayment : sessionOrders) {
            Pedido pedido = qrPayment.getPedido();
            if ("QR_TABLE".equalsIgnoreCase(pedido.getOrderSource())) {
                pedido.setUsuario(waiter);
                pedidoRepository.save(pedido);
            }
        }

        log.info("event=table_session_claimed sessionId={} table={} waiter={}",
                saved.getId(), saved.getMesa().getNumeroMesa(), waiter.getUsername());
        return toResponse(saved);
    }

    /** Permite al mozo asignado o a un Administrador transferir la mesa a otro mozo activo. */
    public TableSessionResponse reassignSession(Integer sessionId, Integer newWaiterId, Usuario operator, boolean isAdmin) {
        tableSessionRepository.lockForClaim(sessionId);
        TableSession session = tableSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Sesión de mesa no encontrada"));
        if (session.getStatus() == TableSessionStatus.CLOSED) {
            throw new ConflictException("No se puede reasignar una sesión cerrada");
        }
        if (!isAdmin && (session.getAssignedWaiter() == null
                || !session.getAssignedWaiter().getId().equals(operator.getId()))) {
            throw new ConflictException("Solo el mozo asignado o el Administrador pueden reasignar esta mesa");
        }

        Usuario newWaiter = usuarioRepository.findById(newWaiterId)
                .orElseThrow(() -> new ResourceNotFoundException("Mozo destino no encontrado"));
        if (!Boolean.TRUE.equals(newWaiter.getActivo()) || !"ROLE_MESERO".equals(newWaiter.getRol())) {
            throw new ConflictException("Selecciona un mozo activo para transferir la mesa");
        }

        session.setAssignedWaiter(newWaiter);
        session.setStatus(TableSessionStatus.ACTIVE);
        if (session.getClaimedAt() == null) {
            session.setClaimedAt(LocalDateTime.now());
        }
        TableSession saved = tableSessionRepository.save(session);

        qrOrderPaymentRepository.findByTableSessionIdOrderByCreatedAtDesc(saved.getId()).stream()
                .filter(order -> order.getStatus() == QrPaymentStatus.PENDING_DIGITAL_VERIFY
                        || order.getStatus() == QrPaymentStatus.PENDING_WAITER_CASH)
                .forEach(order -> {
                    order.getPedido().setUsuario(newWaiter);
                    pedidoRepository.save(order.getPedido());
                });

        // Transferir también la comanda POS activa de la mesa para que el nuevo mozo pueda cobrarla
        pedidoRepository.findActivoPorMesa(saved.getMesa().getId()).ifPresent(activeOrder -> {
            activeOrder.setUsuario(newWaiter);
            pedidoRepository.save(activeOrder);
        });

        log.info("event=table_session_reassigned sessionId={} table={} newWaiter={} by={}",
                saved.getId(), saved.getMesa().getNumeroMesa(), newWaiter.getUsername(), operator.getUsername());
        return toResponse(saved);
    }

    /** Cierra la sesión activa y libera la mesa si no quedan órdenes pendientes de cobro/verificación. */
    public TableSessionResponse closeSession(Integer sessionId, Usuario operator) {
        tableSessionRepository.lockForClaim(sessionId);
        TableSession session = tableSessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Sesión de mesa no encontrada"));
        WaiterOwnership.require(operator, session.getAssignedWaiter() == null ? null : session.getAssignedWaiter().getId());
        if (session.getStatus() == TableSessionStatus.CLOSED) {
            return toResponse(session);
        }
        if (qrOrderPaymentRepository.hasPendingSettlementInSession(session.getId())) {
            throw new ConflictException("Aún hay órdenes QR pendientes de verificación o cobro en esta mesa");
        }
        if (pedidoRepository.findActivoPorMesa(session.getMesa().getId()).isPresent()) {
            throw new ConflictException("La mesa aún tiene una comanda tradicional sin cobrar");
        }

        if (detalles.existsUndeliveredByMesaId(session.getMesa().getId())) {
            throw new ConflictException("La mesa tiene ítems pendientes de entrega");
        }
        session.setStatus(TableSessionStatus.CLOSED);
        session.setClosedAt(LocalDateTime.now());
        TableSession saved = tableSessionRepository.save(session);

        Mesa mesa = session.getMesa();
        mesa.setEstado("LIBRE");
        mesaRepository.save(mesa);

        log.info("event=table_session_closed sessionId={} table={} by={}",
                saved.getId(), mesa.getNumeroMesa(), operator.getUsername());
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<WaiterOptionResponse> listWaiters() {
        return usuarioRepository.findByRolAndActivoTrue("ROLE_MESERO").stream()
                .map(waiter -> new WaiterOptionResponse(waiter.getId(), waiter.getNombreCompleto()))
                .toList();
    }

    private TableSessionResponse toResponse(TableSession session) {
        List<QrOrderPayment> orders = qrOrderPaymentRepository.findByTableSessionIdOrderByCreatedAtDesc(session.getId());
        int pendingCount = (int) orders.stream()
                .filter(o -> o.getStatus() == QrPaymentStatus.PENDING_DIGITAL_VERIFY
                        || o.getStatus() == QrPaymentStatus.PENDING_WAITER_CASH
                        || o.getStatus() == QrPaymentStatus.COLLECTED_BY_WAITER)
                .count();
        long waitingMinutes = session.getStatus() == TableSessionStatus.WAITING_WAITER
                ? Math.max(0L, Duration.between(session.getOpenedAt(), LocalDateTime.now()).toMinutes())
                : 0L;

        return new TableSessionResponse(
                session.getId(),
                session.getMesa().getId(),
                session.getMesa().getNumeroMesa(),
                session.getAssignedWaiter() != null ? session.getAssignedWaiter().getId() : null,
                session.getAssignedWaiter() != null ? session.getAssignedWaiter().getNombreCompleto() : null,
                session.getAssignedWaiter() != null ? session.getAssignedWaiter().getUsername() : null,
                session.getStatus().name(),
                session.getOpenedAt(),
                session.getClaimedAt(),
                waitingMinutes,
                pendingCount,
                pedidoRepository.findActivoPorMesa(session.getMesa().getId()).isPresent(),
                session.getReservation() != null ? session.getReservation().getId() : null,
                session.getReservation() != null ? session.getReservation().getReservationCode() : null);
    }
}
