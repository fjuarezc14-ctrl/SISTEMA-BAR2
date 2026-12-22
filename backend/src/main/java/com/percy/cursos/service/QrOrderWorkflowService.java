package com.percy.cursos.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.ItemPagoRequest;
import com.percy.cursos.dto.QrOrderRejectRequest;
import com.percy.cursos.dto.QrOrderSummaryResponse;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.DetallePedido;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.QrOrderPayment;
import com.percy.cursos.model.QrPaymentMode;
import com.percy.cursos.model.QrPaymentStatus;
import com.percy.cursos.model.TableSession;
import com.percy.cursos.model.TableSessionStatus;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.WaiterHandover;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.DetallePedidoRepository;
import com.percy.cursos.repository.PedidoRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.TableSessionRepository;
import com.percy.cursos.util.InputSanitizer;

/**
 * Orquestador operativo de órdenes QR:
 * verificación de capturas digitales, confirmación de cobro en efectivo por mozo,
 * liberación al KDS con descuento de stock y liquidación final en caja física.
 */
@Service
@Transactional
public class QrOrderWorkflowService {

    private static final Logger log = LoggerFactory.getLogger(QrOrderWorkflowService.class);

    private final QrOrderPaymentRepository qrOrderPaymentRepository;
    private final PedidoRepository pedidoRepository;
    private final DetallePedidoRepository detallePedidoRepository;
    private final ProductoRepository productoRepository;
    private final TableSessionRepository tableSessionRepository;
    private final TurnoCajaService turnoCajaService;
    private final VentaService ventaService;
    private final WaiterShiftService waiterShifts;

    public QrOrderWorkflowService(
            QrOrderPaymentRepository qrOrderPaymentRepository,
            PedidoRepository pedidoRepository,
            DetallePedidoRepository detallePedidoRepository,
            ProductoRepository productoRepository,
            TableSessionRepository tableSessionRepository,
            TurnoCajaService turnoCajaService,
            VentaService ventaService, WaiterShiftService waiterShifts) {
        this.qrOrderPaymentRepository = qrOrderPaymentRepository;
        this.pedidoRepository = pedidoRepository;
        this.detallePedidoRepository = detallePedidoRepository;
        this.productoRepository = productoRepository;
        this.tableSessionRepository = tableSessionRepository;
        this.turnoCajaService = turnoCajaService;
        this.ventaService = ventaService;
        this.waiterShifts = waiterShifts;
    }

    @Transactional(readOnly = true)
    public List<QrOrderSummaryResponse> listPendingOrders(Usuario operator) {
        List<QrOrderPayment> pending = qrOrderPaymentRepository.findByStatusInOrderByCreatedAtAsc(List.of(
                QrPaymentStatus.PENDING_DIGITAL_VERIFY,
                QrPaymentStatus.PENDING_WAITER_CASH,
                QrPaymentStatus.COLLECTED_BY_WAITER));
        return pending.stream()
                .filter(order -> canSeePendingOrder(order, operator))
                .map(this::toSummary)
                .toList();
    }

    /**
     * Confirma un pago 100% digital (Yape/Plin): descuenta stock, libera el pedido al KDS
     * y registra Venta + Pago en el canal digital (o turno abierto del operador).
     */
    public QrOrderSummaryResponse verifyDigitalPayment(Integer qrPaymentId, Usuario operator) {
        QrOrderPayment qr = findQrPayment(qrPaymentId);
        if (qr.getPaymentMode() != QrPaymentMode.DIGITAL || qr.getStatus() != QrPaymentStatus.PENDING_DIGITAL_VERIFY) {
            throw new ConflictException("Esta orden no está pendiente de verificación digital");
        }

        waiterShifts.requireWaiterCashAllowed(operator);
        ensureOrderAccess(qr.getTableSession(), operator);
        claimSessionIfUnassigned(qr.getTableSession(), operator);
        releaseOrderToKds(qr.getPedido());

        TurnoCaja shift;
        if ("ROLE_CAJERO".equals(operator.getRol())) {
            shift = turnoCajaService.findOpenShiftForUserForUpdate(operator)
                    .orElseGet(() -> turnoCajaService.getOrOpenDigitalChannelShift(operator));
        } else {
            shift = waiterShifts.paymentShift(operator);
        }
        waiterShifts.linkPersonalPayment(qr, shift);
        List<ItemPagoRequest> pagos = List.of(buildPagoRequest(
                qr.getDigitalChannel().name(),
                qr.getDigitalAmount(),
                qr.getDigitalAmount(),
                qr.getOperationCode()));
        ventaService.recordQrOrderSale(qr.getPedido(), shift, operator, pagos);

        qr.getPedido().setEstado("PAGADO");
        pedidoRepository.save(qr.getPedido());

        qr.setStatus(QrPaymentStatus.VERIFIED_AND_SETTLED);
        qr.setVerifiedBy(operator);
        qr.setVerifiedAt(LocalDateTime.now());
        qr.setSettledBy(operator);
        qr.setSettledAt(LocalDateTime.now());
        qr.setSettledTurnoCaja(shift);
        QrOrderPayment saved = qrOrderPaymentRepository.save(qr);

        log.info("event=qr_digital_verified qrPaymentId={} orderId={} operator={} shiftId={}",
                saved.getId(), saved.getPedido().getId(), operator.getUsername(), shift.getId());
        return toSummary(saved);
    }

    @Transactional(readOnly = true)
    public QrOrderSummaryResponse getOrderSummary(Integer qrPaymentId, Usuario operator) {
        QrOrderPayment qr = findQrPayment(qrPaymentId);
        ensureOrderAccess(qr.getTableSession(), operator);
        return toSummary(qr);
    }

    public record SettleQrPosRequest(
            @jakarta.validation.Valid List<ItemPagoRequest> pagos,
            String tipoComprobante,
            String documentoCliente,
            String nombreCliente,
            String direccionCliente) {
        public SettleQrPosRequest(List<ItemPagoRequest> pagos) {
            this(pagos, null, null, null, null);
        }
    }

    /**
     * Cobra una orden QR directamente desde el POS con cualquier método o pago mixto,
     * libera los ítems al KDS y emite el comprobante sin cerrar la sesión de la mesa.
     */
    public QrOrderSummaryResponse settleInPos(Integer qrPaymentId, SettleQrPosRequest req, Usuario operator) {
        if (req == null || req.pagos() == null) {
            throw new BadRequestException("Debe registrar al menos un método de pago");
        }
        for (ItemPagoRequest item : req.pagos()) {
            if (item == null || item.getMontoPagado() == null || item.getMontoPagado().signum() <= 0) {
                throw new BadRequestException("Cada monto de pago debe ser mayor a cero");
            }
        }
        QrOrderPayment qr = findQrPayment(qrPaymentId);
        if (qr.getStatus() != QrPaymentStatus.PENDING_WAITER_CASH
                && qr.getStatus() != QrPaymentStatus.PENDING_DIGITAL_VERIFY) {
            throw new ConflictException("Esta orden QR ya fue cobrada o rechazada");
        }
        waiterShifts.requireWaiterCashAllowed(operator);
        ensureOrderAccess(qr.getTableSession(), operator);
        TurnoCaja shift = waiterShifts.paymentShift(operator);
        claimSessionIfUnassigned(qr.getTableSession(), operator);
        releaseOrderToKds(qr.getPedido());
        waiterShifts.linkPersonalPayment(qr, shift);

        ventaService.recordQrOrderSale(qr.getPedido(), shift, operator, req.pagos(), false,
                req.tipoComprobante(), req.documentoCliente(), req.nombreCliente(), req.direccionCliente());

        LocalDateTime now = LocalDateTime.now();
        qr.getPedido().setEstado("PAGADO");
        pedidoRepository.save(qr.getPedido());

        qr.setStatus(QrPaymentStatus.VERIFIED_AND_SETTLED);
        qr.setCollectedBy(operator);
        qr.setCollectedAt(now);
        qr.setVerifiedBy(operator);
        qr.setVerifiedAt(now);
        qr.setSettledBy(operator);
        qr.setSettledAt(now);
        qr.setSettledTurnoCaja(shift);
        QrOrderPayment saved = qrOrderPaymentRepository.save(qr);

        log.info("event=qr_pos_settled qrPaymentId={} orderId={} operator={} shiftId={}",
                saved.getId(), saved.getPedido().getId(), operator.getUsername(), shift.getId());
        return toSummary(saved);
    }

    /** Registra el cobro en mesa, libera el pedido y emite el comprobante en la misma transacción. */
    public QrOrderSummaryResponse collectCashInTable(Integer qrPaymentId, Usuario operator) {
        QrOrderPayment qr = findQrPayment(qrPaymentId);
        if (qr.getStatus() != QrPaymentStatus.PENDING_WAITER_CASH) {
            throw new ConflictException("Esta orden no está pendiente de cobro en mesa.");
        }

        waiterShifts.requireWaiterCashAllowed(operator);
        ensureOrderAccess(qr.getTableSession(), operator);
        TurnoCaja ledger = waiterShifts.paymentShift(operator);
        claimSessionIfUnassigned(qr.getTableSession(), operator);
        releaseOrderToKds(qr.getPedido());
        waiterShifts.linkPersonalPayment(qr, ledger);
        qr.setCollectedBy(operator);
        qr.setCollectedAt(LocalDateTime.now());
        if (qr.getPaymentMode() == QrPaymentMode.MIXED) {
            qr.setVerifiedBy(operator);
            qr.setVerifiedAt(LocalDateTime.now());
        }
        return toSummary(settleCollectedCash(qr, ledger, operator, null));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void settleLegacyPersonalOrder(QrOrderPayment payment, TurnoCaja ledger, Usuario waiter) {
        settleCollectedCash(payment, ledger, waiter, null, true);
    }

    /**
     * El cajero recibe el efectivo del mozo y lo liquida en su turno físico abierto (arqueo ciego exacto).
     */
    public QrOrderSummaryResponse settleCashInRegister(Integer qrPaymentId, Usuario cashier) {
        QrOrderPayment qr = findQrPayment(qrPaymentId);
        if (qr.getStatus() != QrPaymentStatus.COLLECTED_BY_WAITER) {
            throw new ConflictException("Esta orden no está pendiente de liquidación en caja");
        }

        if (qr.getWaiterShift() != null) {
            throw new ConflictException("Este cobro se entrega con la rendición del turno del mozo.");
        }
        TurnoCaja cashierShift = waiterShifts.paymentShift(cashier);
        return toSummary(settleCollectedCash(qr, cashierShift, cashier, null));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void settleHandoverOrder(QrOrderPayment qr, WaiterHandover handover, TurnoCaja cashierShift, Usuario cashier) {
        if (qr.getStatus() != QrPaymentStatus.COLLECTED_BY_WAITER) {
            throw new ConflictException("Una orden de la rendición ya no está pendiente de liquidación.");
        }
        settleCollectedCash(qr, cashierShift, cashier, handover);
    }

    private QrOrderPayment settleCollectedCash(QrOrderPayment qr, TurnoCaja cashierShift, Usuario cashier,
            WaiterHandover handover) {
        return settleCollectedCash(qr, cashierShift, cashier, handover, handover != null);
    }

    private QrOrderPayment settleCollectedCash(QrOrderPayment qr, TurnoCaja cashierShift, Usuario cashier,
            WaiterHandover handover, boolean atomicReceipt) {
        List<ItemPagoRequest> pagos = new ArrayList<>();
        if (qr.getCashAmount().signum() > 0) {
            pagos.add(buildPagoRequest("EFECTIVO", qr.getCashAmount(), qr.getCashReceived(), null));
        }
        if (qr.getDigitalAmount().signum() > 0 && qr.getDigitalChannel() != null) {
            pagos.add(buildPagoRequest(qr.getDigitalChannel().name(), qr.getDigitalAmount(), qr.getDigitalAmount(), qr.getOperationCode()));
        }

        ventaService.recordQrOrderSale(qr.getPedido(), cashierShift, cashier, pagos, atomicReceipt);
        qr.setHandover(handover);

        qr.getPedido().setEstado("PAGADO");
        pedidoRepository.save(qr.getPedido());

        qr.setStatus(QrPaymentStatus.VERIFIED_AND_SETTLED);
        qr.setSettledBy(cashier);
        qr.setSettledAt(LocalDateTime.now());
        qr.setSettledTurnoCaja(cashierShift);
        QrOrderPayment saved = qrOrderPaymentRepository.save(qr);

        log.info("event=qr_cash_settled_in_register qrPaymentId={} orderId={} cashier={} shiftId={}",
                saved.getId(), saved.getPedido().getId(), cashier.getUsername(), cashierShift.getId());
        return saved;
    }

    /** Rechaza un voucher fraudulento o anula una orden QR antes de que entre al KDS. */
    public QrOrderSummaryResponse rejectOrder(Integer qrPaymentId, QrOrderRejectRequest req, Usuario operator) {
        waiterShifts.requireWaiterCashAllowed(operator);
        QrOrderPayment qr = findQrPayment(qrPaymentId);
        ensureOrderAccess(qr.getTableSession(), operator);
        if (qr.getStatus() == QrPaymentStatus.VERIFIED_AND_SETTLED || qr.getStatus() == QrPaymentStatus.COLLECTED_BY_WAITER) {
            throw new ConflictException("No se puede rechazar una orden ya cobrada o enviada a preparación");
        }
        if (qr.getStatus() == QrPaymentStatus.REJECTED) {
            return toSummary(qr);
        }
        TableSession session = qr.getTableSession();
        if ("ROLE_MESERO".equalsIgnoreCase(operator.getRol())
                && session.getAssignedWaiter() != null
                && !session.getAssignedWaiter().getId().equals(operator.getId())) {
            throw new ConflictException("Esta mesa está siendo atendida por "
                    + session.getAssignedWaiter().getNombreCompleto());
        }

        String reason = InputSanitizer.cleanText(req.reason());
        if (reason == null) {
            throw new BadRequestException("Debe indicar el motivo del rechazo");
        }
        if (reason.length() > 200) {
            reason = reason.substring(0, 200);
        }
        Pedido pedido = qr.getPedido();
        pedido.setEstado("ANULADO");
        for (DetallePedido d : pedido.getDetalles()) {
            if ("HOLD".equalsIgnoreCase(d.getEstadoPreparacion())) {
                Producto producto = productoRepository.findByIdForUpdate(d.getProducto().getId())
                        .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado"));
                producto.moverExistencias(d.getCantidad());
                productoRepository.save(producto);
            }
            d.setEstadoPreparacion("ANULADO");
            detallePedidoRepository.save(d);
        }
        pedidoRepository.save(pedido);

        qr.getPedido().releaseReservationCredit();
        qr.setStatus(QrPaymentStatus.REJECTED);
        qr.setRejectionReason(reason);
        qr.setVerifiedBy(operator);
        qr.setVerifiedAt(LocalDateTime.now());
        QrOrderPayment saved = qrOrderPaymentRepository.save(qr);

        log.info("event=qr_order_rejected qrPaymentId={} orderId={} operator={} reason={}",
                saved.getId(), pedido.getId(), operator.getUsername(), reason);
        return toSummary(saved);
    }

    private boolean canSeePendingOrder(QrOrderPayment order, Usuario operator) {
        if ("ROLE_MESERO".equals(operator.getRol()) && order.getWaiterShift() != null) {
            return order.getWaiterShift().getWaiter().getId().equals(operator.getId());
        }
        return canHandleAssignedOrder(order.getTableSession(), operator);
    }

    private boolean canHandleAssignedOrder(TableSession session, Usuario operator) {
        Usuario waiter = session.getAssignedWaiter();
        return !"ROLE_MESERO".equals(operator.getRol()) || waiter == null || waiter.getId().equals(operator.getId());
    }

    private void ensureOrderAccess(TableSession session, Usuario operator) {
        if (!canHandleAssignedOrder(session, operator)) {
            throw new AccessDeniedException("Este pedido está asignado a otro mozo");
        }
    }

    private void claimSessionIfUnassigned(TableSession session, Usuario operator) {
        if (session.getAssignedWaiter() == null
                && ("ROLE_MESERO".equalsIgnoreCase(operator.getRol())
                        || "ROLE_ADMIN".equalsIgnoreCase(operator.getRol()))) {
            session.setAssignedWaiter(operator);
            session.setStatus(TableSessionStatus.ACTIVE);
            session.setClaimedAt(LocalDateTime.now());
            tableSessionRepository.saveAndFlush(session);
            // Vincular las órdenes QR de esta sesión al mozo que la reclamó
            for (QrOrderPayment existing : qrOrderPaymentRepository.findByTableSessionIdOrderByCreatedAtDesc(session.getId())) {
                if ("QR_TABLE".equalsIgnoreCase(existing.getPedido().getOrderSource())) {
                    existing.getPedido().setUsuario(operator);
                    pedidoRepository.save(existing.getPedido());
                }
            }
        }
    }

    private void releaseOrderToKds(Pedido pedido) {
        LocalDateTime now = LocalDateTime.now();
        for (DetallePedido dp : pedido.getDetalles()) {
            // El stock ya fue reservado al crear la orden en PublicKioskService;
            // aquí solo se libera el ítem al KDS para su preparación.
            dp.setEstadoPreparacion("PENDIENTE");
            dp.setFechaHoraEnvio(now);
            detallePedidoRepository.save(dp);
        }
    }

    private ItemPagoRequest buildPagoRequest(String method, java.math.BigDecimal paid, java.math.BigDecimal received, String opCode) {
        ItemPagoRequest item = new ItemPagoRequest();
        item.setMetodoPago(method);
        item.setMontoPagado(paid);
        item.setMontoRecibido(received);
        item.setReferenciaOperacion(opCode);
        return item;
    }

    private QrOrderPayment findQrPayment(Integer qrPaymentId) {
        return qrOrderPaymentRepository.findById(qrPaymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Pago de orden QR no encontrado con ID: " + qrPaymentId));
    }

    private QrOrderSummaryResponse toSummary(QrOrderPayment qr) {
        Pedido p = qr.getPedido();
        TableSession session = qr.getTableSession();
        long waitingMinutes = Math.max(0L, Duration.between(qr.getCreatedAt(), LocalDateTime.now()).toMinutes());
        String receiptUrl = qr.getReceiptImagePath() != null
                ? "/api/v1/files/payment-receipts/" + qr.getReceiptImagePath()
                : null;

        List<QrOrderSummaryResponse.ItemSummary> items = p.getDetalles().stream()
                .map(d -> new QrOrderSummaryResponse.ItemSummary(
                        d.getProducto().getNombre(),
                        d.getCantidad(),
                        d.getSubtotal(),
                        d.getNotasPreparacion(),
                        d.getEstadoPreparacion()))
                .toList();

        return new QrOrderSummaryResponse(
                qr.getId(),
                p.getId(),
                session.getId(),
                session.getMesa().getId(),
                session.getMesa().getNumeroMesa(),
                session.getStatus().name(),
                session.getAssignedWaiter() != null ? session.getAssignedWaiter().getId() : null,
                session.getAssignedWaiter() != null ? session.getAssignedWaiter().getNombreCompleto() : null,
                session.getAssignedWaiter() != null ? session.getAssignedWaiter().getUsername() : null,
                p.getEstado(),
                qr.getPaymentMode().name(),
                qr.getStatus().name(),
                qr.getDigitalChannel() != null ? qr.getDigitalChannel().name() : null,
                p.amountToCollect(),
                p.getReservationCredit(),
                qr.getDigitalAmount(),
                qr.getCashAmount(),
                qr.getCashReceived(),
                qr.getPayerName(),
                qr.getOperationCode(),
                receiptUrl,
                qr.getCollectedBy() != null ? qr.getCollectedBy().getNombreCompleto() : null,
                qr.getVerifiedBy() != null ? qr.getVerifiedBy().getNombreCompleto() : null,
                qr.getRejectionReason(),
                qr.getCreatedAt(),
                waitingMinutes,
                qr.getWaiterShift() != null,
                items);
    }
}
