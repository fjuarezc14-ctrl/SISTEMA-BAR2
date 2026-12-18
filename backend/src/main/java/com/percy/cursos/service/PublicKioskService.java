package com.percy.cursos.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import com.percy.cursos.dto.PublicKioskMenuResponse;
import com.percy.cursos.dto.PublicKioskOrderRequest;
import com.percy.cursos.dto.PublicKioskOrderResponse;
import com.percy.cursos.dto.PublicPaymentMethodResponse;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Categoria;
import com.percy.cursos.model.DetallePedido;
import com.percy.cursos.model.DigitalPaymentChannel;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.QrOrderPayment;
import com.percy.cursos.model.QrPaymentMode;
import com.percy.cursos.model.QrPaymentStatus;
import com.percy.cursos.model.TableSession;
import com.percy.cursos.model.TableSessionStatus;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.CategoriaRepository;
import com.percy.cursos.repository.CashRegisterRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.PedidoRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.TableSessionRepository;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.storage.FileStorageService;
import com.percy.cursos.service.storage.StorageArea;
import com.percy.cursos.service.storage.StoredFile;
import com.percy.cursos.util.InputSanitizer;

/**
 * Servicio público del kiosco QR en mesa (estilo KFC):
 * expone la carta digital, recibe pedidos con pago digital/efectivo/mixto + captura
 * y retorna el seguimiento en vivo de las rondas de la sesión actual.
 */
@Service
@Transactional
public class PublicKioskService {

    private static final Logger log = LoggerFactory.getLogger(PublicKioskService.class);

    private final MesaRepository mesaRepository;
    private final CategoriaRepository categoriaRepository;
    private final ProductoRepository productoRepository;
    private final TableSessionRepository tableSessionRepository;
    private final PedidoRepository pedidoRepository;
    private final QrOrderPaymentRepository qrOrderPaymentRepository;
    private final UsuarioRepository usuarioRepository;
    private final PaymentMethodSettingService paymentMethodSettingService;
    private final FileStorageService fileStorageService;
    private final KioskRateLimitService rateLimitService;
    private final CashRegisterRepository cashRegisterRepository;

    public PublicKioskService(
            MesaRepository mesaRepository,
            CategoriaRepository categoriaRepository,
            ProductoRepository productoRepository,
            TableSessionRepository tableSessionRepository,
            PedidoRepository pedidoRepository,
            QrOrderPaymentRepository qrOrderPaymentRepository,
            UsuarioRepository usuarioRepository,
            PaymentMethodSettingService paymentMethodSettingService,
            FileStorageService fileStorageService,
            KioskRateLimitService rateLimitService,
            CashRegisterRepository cashRegisterRepository) {
        this.mesaRepository = mesaRepository;
        this.categoriaRepository = categoriaRepository;
        this.productoRepository = productoRepository;
        this.tableSessionRepository = tableSessionRepository;
        this.pedidoRepository = pedidoRepository;
        this.qrOrderPaymentRepository = qrOrderPaymentRepository;
        this.usuarioRepository = usuarioRepository;
        this.paymentMethodSettingService = paymentMethodSettingService;
        this.fileStorageService = fileStorageService;
        this.rateLimitService = rateLimitService;
        this.cashRegisterRepository = cashRegisterRepository;
    }

    public record SessionEntry(String sessionToken, String tableNumber) {}

    public SessionEntry enterTableByQrToken(String tableQrToken) {
        if (tableQrToken == null || tableQrToken.isBlank()) {
            throw new BadRequestException("Código QR de mesa inválido");
        }
        String cleanToken = tableQrToken.trim();
        mesaRepository.lockForQrOrder(cleanToken);
        Mesa mesa = findTableByQrToken(cleanToken);
        if (!mesa.isQrEnabled()) {
            throw new ConflictException("Los pedidos por QR están deshabilitados temporalmente para esta mesa");
        }
        if ("LIBRE".equalsIgnoreCase(mesa.getEstado())) {
            mesa.setEstado("OCUPADA");
            mesaRepository.save(mesa);
        }

        TableSession session = tableSessionRepository.findCurrentByMesaId(mesa.getId())
                .orElseGet(() -> {
                    TableSession created = new TableSession(mesa, null, TableSessionStatus.WAITING_WAITER);
                    return tableSessionRepository.save(created);
                });
        if (session.getSessionToken() == null || session.getSessionToken().isBlank()) {
            session.setSessionToken(java.util.UUID.randomUUID().toString());
            session = tableSessionRepository.save(session);
        }
        if ("LIBRE".equalsIgnoreCase(mesa.getEstado())) {
            mesa.setEstado("OCUPADA");
            mesaRepository.save(mesa);
        }
        return new SessionEntry(session.getSessionToken(), mesa.getNumeroMesa());
    }

    @Transactional(readOnly = true)
    public PublicKioskMenuResponse loadKioskMenuBySession(String sessionToken) {
        TableSession session = findActiveSessionByToken(sessionToken);
        return buildKioskMenuResponse(session.getMesa(), session);
    }

    @Transactional(readOnly = true)
    public PublicKioskMenuResponse loadKioskMenu(String qrToken) {
        Mesa mesa = findTableByQrToken(qrToken);
        TableSession activeSession = tableSessionRepository.findCurrentByMesaId(mesa.getId()).orElse(null);
        return buildKioskMenuResponse(mesa, activeSession);
    }

    private PublicKioskMenuResponse buildKioskMenuResponse(Mesa mesa, TableSession activeSession) {

        List<PublicKioskMenuResponse.CategoryItem> categories = categoriaRepository.findByActivoTrue().stream()
                .map(c -> new PublicKioskMenuResponse.CategoryItem(c.getId(), c.getNombre(), c.getDescripcion(), c.getEstacion()))
                .toList();

        List<PublicKioskMenuResponse.ProductItem> products = productoRepository.findByDisponibleTrue().stream()
                .filter(p -> p.getStockActual() != null && p.getStockActual() > 0)
                .map(p -> new PublicKioskMenuResponse.ProductItem(
                        p.getId(),
                        p.getCategoria() != null ? p.getCategoria().getId() : null,
                        p.getNombre(),
                        p.getPrecioVenta(),
                        p.getStockActual()))
                .toList();

        List<PublicPaymentMethodResponse> paymentMethods = paymentMethodSettingService.listPublic();

        return new PublicKioskMenuResponse(
                mesa.getId(),
                mesa.getNumeroMesa(),
                mesa.getCapacidad(),
                mesa.getEstado(),
                mesa.isQrEnabled(),
                activeSession != null ? activeSession.getId() : null,
                activeSession != null ? activeSession.getStatus().name() : null,
                activeSession != null && activeSession.getAssignedWaiter() != null
                        ? activeSession.getAssignedWaiter().getNombreCompleto()
                        : null,
                categories,
                products,
                paymentMethods);
    }

    @Transactional(readOnly = true)
    public List<PublicKioskOrderResponse> listOrdersBySession(String sessionToken) {
        TableSession session = findActiveSessionByToken(sessionToken);
        return qrOrderPaymentRepository.findByTableSessionIdOrderByCreatedAtDesc(session.getId()).stream()
                .map(this::toPublicOrderResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PublicKioskOrderResponse> listCurrentSessionOrders(String qrToken) {
        Mesa mesa = findTableByQrToken(qrToken);
        TableSession activeSession = tableSessionRepository.findCurrentByMesaId(mesa.getId()).orElse(null);
        if (activeSession == null) {
            return List.of();
        }
        return qrOrderPaymentRepository.findByTableSessionIdOrderByCreatedAtDesc(activeSession.getId()).stream()
                .map(this::toPublicOrderResponse)
                .toList();
    }

    public PublicKioskOrderResponse placeOrderBySession(
            String sessionToken,
            PublicKioskOrderRequest req,
            MultipartFile receiptFile,
            String clientIp) {
        rateLimitService.checkAllowed(clientIp);
        // QA-024: Bloqueo pesimista desde primera lectura sobre TableSession para evitar carrera con closeSession
        TableSession session = findActiveSessionByTokenForUpdate(sessionToken);
        Mesa mesa = session.getMesa();
        if (!mesa.isQrEnabled()) {
            throw new ConflictException("Los pedidos por QR están deshabilitados temporalmente para esta mesa");
        }
        QrPaymentMode paymentMode = parsePaymentMode(req.paymentMode());
        if (paymentMode != QrPaymentMode.CASH) {
            cashRegisterRepository.lockForOperationCode(CashRegisterBootstrapService.DIGITAL_REGISTER_CODE);
        }
        return createOrderForMesaAndSession(mesa, session, req, receiptFile, paymentMode);
    }

    public PublicKioskOrderResponse placeOrder(
            String qrToken,
            PublicKioskOrderRequest req,
            MultipartFile receiptFile,
            String clientIp) {
        rateLimitService.checkAllowed(clientIp);
        if (qrToken == null || qrToken.isBlank()) {
            throw new BadRequestException("Código QR de mesa inválido");
        }
        QrPaymentMode paymentMode = parsePaymentMode(req.paymentMode());
        mesaRepository.lockForQrOrder(qrToken.trim());
        if (paymentMode != QrPaymentMode.CASH) {
            cashRegisterRepository.lockForOperationCode(CashRegisterBootstrapService.DIGITAL_REGISTER_CODE);
        }
        Mesa mesa = findTableByQrToken(qrToken);

        if (!mesa.isQrEnabled()) {
            throw new ConflictException("Los pedidos por QR están deshabilitados temporalmente para esta mesa");
        }

        // 1. Obtener o abrir sesión de mesa (si ya tiene mozo asignado, el pedido va directo a él)
        TableSession session = tableSessionRepository.findCurrentByMesaId(mesa.getId())
                .orElseGet(() -> {
                    TableSession created = new TableSession(mesa, null, TableSessionStatus.WAITING_WAITER);
                    mesa.setEstado("OCUPADA");
                    mesaRepository.save(mesa);
                    return tableSessionRepository.save(created);
                });

        return createOrderForMesaAndSession(mesa, session, req, receiptFile, paymentMode);
    }

    private PublicKioskOrderResponse createOrderForMesaAndSession(
            Mesa mesa,
            TableSession session,
            PublicKioskOrderRequest req,
            MultipartFile receiptFile,
            QrPaymentMode paymentMode) {
        if (!"OCUPADA".equalsIgnoreCase(mesa.getEstado())) {
            mesa.setEstado("OCUPADA");
            mesaRepository.save(mesa);
        }

        // 2. Construir el Pedido y reservar el stock inmediatamente (se devuelve si la orden es rechazada)
        // Si la sesión aún no tiene mozo asignado, se usa un usuario del sistema temporalmente
        // para respetar la restricción NOT NULL de pedidos.usuario_id en bases existentes
        Usuario orderOwner = session.getAssignedWaiter() != null
                ? session.getAssignedWaiter()
                : resolveFallbackOrderUser();

        Pedido pedido = new Pedido();
        pedido.setMesa(mesa);
        pedido.setTableSession(session);
        pedido.setUsuario(orderOwner);
        pedido.setTipoPedido("MESA");
        pedido.setOrderSource("QR_TABLE");
        pedido.setNumeroComensales(mesa.getCapacidad() != null ? mesa.getCapacidad() : 1);
        pedido.setFechaHoraApertura(LocalDateTime.now());
        pedido.setReferenciaCliente(truncate(InputSanitizer.cleanText(req.customerReference()), 80));
        pedido.setEstado(paymentMode == QrPaymentMode.DIGITAL
                ? "AWAITING_PAYMENT_VERIFY"
                : "AWAITING_CASH_COLLECTION");

        for (PublicKioskOrderRequest.CartItem item : req.items()) {
            Producto producto = productoRepository.findByIdForUpdate(item.productId())
                    .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado: " + item.productId()));
            if (!Boolean.TRUE.equals(producto.getDisponible()) || producto.getStockActual() == null
                    || producto.getStockActual() < item.quantity()) {
                throw new ConflictException("Stock insuficiente para " + producto.getNombre()
                        + " (disponible: " + (producto.getStockActual() != null ? producto.getStockActual() : 0) + ")");
            }
            producto.moverExistencias(-item.quantity());
            productoRepository.save(producto);

            String cleanNotes = truncate(InputSanitizer.cleanText(item.notes()), 150);
            DetallePedido detalle = new DetallePedido(producto, item.quantity(), producto.getPrecioVenta(), cleanNotes);
            // HOLD evita que el KDS prepare tragos antes de verificar el voucher o cobrar el efectivo
            detalle.setEstadoPreparacion("HOLD");
            pedido.addDetalle(detalle);
        }

        // 3. Validar montos y evidencias según modalidad de pago
        BigDecimal total = pedido.getTotalAcumulado().subtract(pedido.applyReservationCredit());
        QrOrderPayment qrPayment = buildAndValidatePayment(req, paymentMode, total, receiptFile);

        Pedido savedPedido = pedidoRepository.save(pedido);
        qrPayment.setPedido(savedPedido);
        qrPayment.setTableSession(session);
        QrOrderPayment savedPayment = qrOrderPaymentRepository.save(qrPayment);

        log.info("event=kiosk_order_placed orderId={} sessionId={} table={} mode={} total={}",
                savedPedido.getId(), session.getId(), mesa.getNumeroMesa(), paymentMode, total);
        return toPublicOrderResponse(savedPayment);
    }

    private QrOrderPayment buildAndValidatePayment(
            PublicKioskOrderRequest req,
            QrPaymentMode mode,
            BigDecimal total,
            MultipartFile receiptFile) {
        QrOrderPayment payment = new QrOrderPayment();
        payment.setPaymentMode(mode);

        BigDecimal digitalAmount = req.digitalAmount() != null ? req.digitalAmount() : BigDecimal.ZERO;
        BigDecimal cashAmount = req.cashAmount() != null ? req.cashAmount() : BigDecimal.ZERO;

        if (mode == QrPaymentMode.DIGITAL) {
            if (req.digitalAmount() != null && req.digitalAmount().compareTo(total) != 0) {
                throw new ConflictException("El precio de uno o más productos cambió (total actual: S/ "
                        + total + "). Actualiza la carta antes de confirmar tu pago.");
            }
            digitalAmount = total;
            cashAmount = BigDecimal.ZERO;
            validateDigitalPart(req, receiptFile, payment);
            payment.setStatus(QrPaymentStatus.PENDING_DIGITAL_VERIFY);
        } else if (mode == QrPaymentMode.CASH) {
            digitalAmount = BigDecimal.ZERO;
            cashAmount = total;
            if (req.cashReceived() != null && req.cashReceived().compareTo(cashAmount) < 0) {
                throw new BadRequestException("El monto con el que pagarás no puede ser menor al total");
            }
            payment.setCashReceived(req.cashReceived() != null ? req.cashReceived() : cashAmount);
            payment.setStatus(QrPaymentStatus.PENDING_WAITER_CASH);
        } else {
            // Pago MIXTO: parte digital con captura + parte en efectivo al mozo
            if (digitalAmount.signum() <= 0 || cashAmount.signum() <= 0) {
                throw new BadRequestException("En pago mixto debes indicar un monto digital y un monto en efectivo mayores a 0");
            }
            if (digitalAmount.add(cashAmount).compareTo(total) != 0) {
                throw new BadRequestException("La suma del pago digital y efectivo debe coincidir con el total (S/ " + total + ")");
            }
            if (req.cashReceived() != null && req.cashReceived().compareTo(cashAmount) < 0) {
                throw new BadRequestException("El efectivo recibido no puede ser menor al monto en efectivo");
            }
            validateDigitalPart(req, receiptFile, payment);
            payment.setCashReceived(req.cashReceived() != null ? req.cashReceived() : cashAmount);
            payment.setStatus(QrPaymentStatus.PENDING_WAITER_CASH);
        }

        payment.setDigitalAmount(digitalAmount);
        payment.setCashAmount(cashAmount);
        return payment;
    }

    private void validateDigitalPart(PublicKioskOrderRequest req, MultipartFile receiptFile, QrOrderPayment payment) {
        DigitalPaymentChannel channel = DigitalPaymentChannel.parse(req.digitalChannel())
                .orElseThrow(() -> new BadRequestException("Debe seleccionar un canal digital válido (YAPE o PLIN)"));
        String payerName = cleanRequired(req.payerName(), "Debe ingresar el nombre de quien realizó el pago", 100);
        String opCode = cleanRequired(req.operationCode(), "Debe ingresar el código de operación del pago", 60);

        // Candado anti-voucher repetido: un código de operación ya usado no puede reutilizarse
        if (qrOrderPaymentRepository.existsByOperationCodeIgnoreCase(opCode)) {
            throw new ConflictException("El código de operación '" + opCode + "' ya fue registrado en otro pedido");
        }

        if (receiptFile == null || receiptFile.isEmpty()) {
            throw new BadRequestException("Debe adjuntar la captura del pago realizado por " + channel.name());
        }

        StoredFile stored = fileStorageService.store(receiptFile, StorageArea.PAYMENT_RECEIPT);
        payment.setDigitalChannel(channel);
        payment.setPayerName(payerName);
        payment.setOperationCode(opCode);
        payment.setReceiptImagePath(stored.fileName());
    }

    private String cleanRequired(String raw, String message, int maxLength) {
        String cleaned = InputSanitizer.cleanText(raw);
        if (cleaned == null) {
            throw new BadRequestException(message);
        }
        return truncate(cleaned, maxLength);
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private QrPaymentMode parsePaymentMode(String rawMode) {
        if (rawMode == null || rawMode.isBlank()) {
            throw new BadRequestException("Debe seleccionar la modalidad de pago");
        }
        try {
            return QrPaymentMode.valueOf(rawMode.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Modalidad de pago inválida: " + rawMode);
        }
    }

    private Usuario resolveFallbackOrderUser() {
        return usuarioRepository.findByUsername("admin")
                .or(() -> usuarioRepository.findAll().stream().findFirst())
                .orElseThrow(() -> new IllegalStateException("No existen usuarios registrados en el sistema"));
    }

    private TableSession findActiveSessionByToken(String sessionToken) {
        if (sessionToken == null || sessionToken.isBlank()) {
            throw new BadRequestException("Sesión de mesa inválida");
        }
        TableSession session = tableSessionRepository.findBySessionToken(sessionToken.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Sesión de mesa no encontrada"));
        if (session.getStatus() == TableSessionStatus.CLOSED) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.GONE,
                    "Esta sesión ya finalizó. Escanea el QR de tu mesa para iniciar una nueva atención.");
        }
        return session;
    }

    private TableSession findActiveSessionByTokenForUpdate(String sessionToken) {
        if (sessionToken == null || sessionToken.isBlank()) {
            throw new BadRequestException("Sesión de mesa inválida");
        }
        TableSession session = tableSessionRepository.findBySessionTokenForUpdate(sessionToken.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Sesión de mesa no encontrada"));
        if (session.getStatus() == TableSessionStatus.CLOSED) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.GONE,
                    "Esta sesión ya finalizó. Escanea el QR de tu mesa para iniciar una nueva atención.");
        }
        return session;
    }

    private Mesa findTableByQrToken(String qrToken) {
        if (qrToken == null || qrToken.isBlank()) {
            throw new BadRequestException("Código QR de mesa inválido");
        }
        return mesaRepository.findByQrToken(qrToken.trim())
                .orElseThrow(() -> new ResourceNotFoundException("No se encontró ninguna mesa asociada a este código QR"));
    }

    private PublicKioskOrderResponse toPublicOrderResponse(QrOrderPayment qr) {
        Pedido p = qr.getPedido();
        TableSession session = qr.getTableSession();
        List<PublicKioskOrderResponse.OrderItemView> items = p.getDetalles().stream()
                .map(d -> new PublicKioskOrderResponse.OrderItemView(
                        d.getProducto().getNombre(),
                        d.getCantidad(),
                        d.getSubtotal(),
                        d.getNotasPreparacion(),
                        d.getEstadoPreparacion()))
                .toList();

        return new PublicKioskOrderResponse(
                p.getId(),
                session.getId(),
                p.getEstado(),
                qr.getPaymentMode().name(),
                qr.getStatus().name(),
                qr.getDigitalChannel() != null ? qr.getDigitalChannel().name() : null,
                p.amountToCollect(),
                qr.getDigitalAmount(),
                qr.getCashAmount(),
                session.getAssignedWaiter() != null ? session.getAssignedWaiter().getNombreCompleto() : null,
                qr.getRejectionReason(),
                qr.getCreatedAt(),
                items);
    }
}
