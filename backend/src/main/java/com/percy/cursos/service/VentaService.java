package com.percy.cursos.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.AnularItemRequest;
import com.percy.cursos.dto.CobrarVentaRequest;
import com.percy.cursos.dto.CrearPedidoRequest;
import com.percy.cursos.dto.ItemPagoRequest;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Anulacion;
import com.percy.cursos.model.BarEvent;
import com.percy.cursos.model.DetallePedido;
import com.percy.cursos.model.DetalleVenta;
import com.percy.cursos.model.IssuedTicket;
import com.percy.cursos.model.IssuedTicketStatus;
import com.percy.cursos.model.Pago;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.QrPaymentStatus;
import com.percy.cursos.model.TicketTier;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.Venta;
import com.percy.cursos.repository.AnulacionRepository;
import com.percy.cursos.repository.BarEventRepository;
import com.percy.cursos.repository.IssuedTicketRepository;
import com.percy.cursos.repository.PedidoRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.TicketTierRepository;
import com.percy.cursos.repository.VentaRepository;
import com.percy.cursos.service.comprobante.ComprobanteFactory;

@Service
@Transactional
public class VentaService {

    private final VentaRepository ventaRepository;
    private final PedidoRepository pedidoRepository;
    private final PedidoService pedidoService;
    private final MesaService mesaService;
    private final TurnoCajaService turnoCajaService;
    private final ComprobanteFactory comprobanteFactory;
    private final ProductoRepository productoRepository;
    private final AnulacionRepository anulacionRepository;
    private final IssuedTicketRepository issuedTicketRepository;
    private final TicketTierRepository ticketTierRepository;
    private final BarEventRepository barEventRepository;
    private final QrOrderPaymentRepository qrOrderPaymentRepository;
    private final ReceiptSeriesCounterService receiptSeriesCounterService;
    private final WaiterShiftService waiterShifts;

    public VentaService(
            VentaRepository ventaRepository,
            PedidoRepository pedidoRepository,
            PedidoService pedidoService,
            MesaService mesaService,
            TurnoCajaService turnoCajaService,
            ComprobanteFactory comprobanteFactory,
            ProductoRepository productoRepository,
            AnulacionRepository anulacionRepository,
            IssuedTicketRepository issuedTicketRepository,
            TicketTierRepository ticketTierRepository,
            BarEventRepository barEventRepository,
            QrOrderPaymentRepository qrOrderPaymentRepository,
            ReceiptSeriesCounterService receiptSeriesCounterService, WaiterShiftService waiterShifts) {
        this.waiterShifts = waiterShifts;
        this.ventaRepository = ventaRepository;
        this.pedidoRepository = pedidoRepository;
        this.pedidoService = pedidoService;
        this.mesaService = mesaService;
        this.turnoCajaService = turnoCajaService;
        this.comprobanteFactory = comprobanteFactory;
        this.productoRepository = productoRepository;
        this.anulacionRepository = anulacionRepository;
        this.issuedTicketRepository = issuedTicketRepository;
        this.ticketTierRepository = ticketTierRepository;
        this.barEventRepository = barEventRepository;
        this.qrOrderPaymentRepository = qrOrderPaymentRepository;
        this.receiptSeriesCounterService = receiptSeriesCounterService;
    }

    @Transactional(readOnly = true)
    public List<Venta> listarTodas() {
        return ventaRepository.findAll();
    }

    @Transactional(readOnly = true)
    public Venta obtenerPorId(Integer id) {
        return ventaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Venta no encontrada con ID: " + id));
    }

    public Pedido obtenerPreCuentaPorMesa(Integer mesaId, Usuario operator) {
        Pedido pedido = pedidoService.obtenerComandaActivaPorMesa(mesaId);
        requireOwnTable(pedido, operator);
        // Pasa automáticamente la mesa al estado amarillo PIDIENDO_CUENTA
        mesaService.solicitarCuenta(mesaId, operator);
        return pedido;
    }

    private void requireOwnTable(Pedido order, Usuario operator) {
        if ("ROLE_MESERO".equals(operator.getRol()) && (order.getMesa() == null || order.getUsuario() == null
                || !operator.getId().equals(order.getUsuario().getId()))) {
            throw new AccessDeniedException("Solo puedes cobrar mesas que atiendes.");
        }
    }

    public Venta cobrarCuenta(CobrarVentaRequest req, Usuario cajero) {
        // 1. Multicaja: el cobro se registra en el turno abierto del operador que lo ejecuta (arqueo ciego individual)
        TurnoCaja turnoActual = waiterShifts.paymentShift(cajero);

        Pedido pedido = null;
        BigDecimal totalAdeudado;

        // 2. Determinar si es cobro de comanda de mesa o venta rápida en barra
        if (req.getPedidoId() != null) {
            pedido = pedidoRepository.findForCheckout(req.getPedidoId())
                    .orElseThrow(() -> new ResourceNotFoundException("Pedido no encontrado con ID: " + req.getPedidoId()));

            requireOwnTable(pedido, cajero);
            if ("QR_TABLE".equalsIgnoreCase(pedido.getOrderSource())) {
                throw new ConflictException("Las órdenes QR en mesa deben verificarse o liquidarse desde el panel de Órdenes QR");
            }
            if ("ANULADO".equalsIgnoreCase(pedido.getEstado())) {
                throw new ConflictException("Esta comanda fue anulada y no puede cobrarse");
            }
            if ("PAGADO".equalsIgnoreCase(pedido.getEstado())) {
                throw new ConflictException("Esta comanda ya ha sido pagada anteriormente");
            }
            totalAdeudado = pedido.getTotalAcumulado();
        } else {
            if ("ROLE_MESERO".equals(cajero.getRol())) {
                throw new AccessDeniedException("Selecciona una de tus mesas para cobrar.");
            }
            // Venta rápida directa en barra sin mesa
            if (req.getItemsDirectos() == null || req.getItemsDirectos().isEmpty()) {
                throw new ConflictException("Debe seleccionar al menos un producto para la venta rápida en barra");
            }
            CrearPedidoRequest pedidoReq = new CrearPedidoRequest();
            pedidoReq.setMesaId(null);
            pedidoReq.setTipoPedido("VENTA_RAPIDA");
            pedidoReq.setItems(req.getItemsDirectos());
            // Venta directa en mostrador: la referencia viaja al KDS para que barra sepa a quién entregar
            String ref = req.getReferenciaCliente();
            pedidoReq.setReferenciaCliente(ref != null && !ref.isBlank() ? ref.trim() : "Mostrador");
            pedido = pedidoService.registrarComanda(pedidoReq, cajero);
            totalAdeudado = pedido.getTotalAcumulado();
        }

        if (totalAdeudado == null || totalAdeudado.signum() <= 0) {
            throw new ConflictException("La comanda no tiene consumos que cobrar");
        }

        BigDecimal credit = pedido.applyReservationCredit();
        totalAdeudado = totalAdeudado.subtract(credit);
        // 3. Validar pagos defensivamente
        if (req.getPagos() == null || (req.getPagos().isEmpty() && totalAdeudado.signum() > 0)) {
            throw new ConflictException("Debe registrar al menos un método de pago");
        }

        BigDecimal totalPagado = req.getPagos().stream()
                .map(ItemPagoRequest::getMontoPagado)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (totalPagado.compareTo(totalAdeudado) != 0) {
            throw new ConflictException("El total pagado (S/ " + totalPagado + ") no coincide con el total adeudado (S/ " + totalAdeudado + ")");
        }

        // 4. La fábrica crea el comprobante (boleta, factura o ticket) con su serie y datos del cliente validados
        Venta venta = comprobanteFactory.crear(req.getTipoComprobante(), req, totalAdeudado);
        venta.setPedido(pedido);
        venta.setUsuario(cajero);
        venta.setTurnoCaja(turnoActual);
        venta.setCashRegister(turnoActual.getCashRegister());
        venta.setFechaHoraEmision(LocalDateTime.now());
        venta.setReservationCredit(credit);
        venta.setTotalVenta(totalAdeudado);

        // Desglose fiscal (Base imponible e IGV 18%)
        BigDecimal subtotal = totalAdeudado.divide(new BigDecimal("1.18"), 2, RoundingMode.HALF_UP);
        BigDecimal igv = totalAdeudado.subtract(subtotal);
        venta.setSubtotal(subtotal);
        venta.setIgv(igv);

        // 5. Copiar los ítems del pedido a DetalleVenta
        for (DetallePedido dp : pedido.getDetalles()) {
            DetalleVenta dv = new DetalleVenta(dp.getProducto(), dp.getCantidad(), dp.getPrecioUnitario());
            venta.addDetalle(dv);
        }

        // 6. Registrar los pagos y acumular en el turno de caja
        for (ItemPagoRequest pr : req.getPagos()) {
            String metodo = pr.getMetodoPago() == null ? "" : pr.getMetodoPago().trim().toUpperCase();
            if (!java.util.List.of("EFECTIVO", "YAPE", "PLIN", "TARJETA").contains(metodo)) {
                throw new ConflictException("Método de pago no válido: " + pr.getMetodoPago());
            }
            BigDecimal recibido = pr.getMontoRecibido();
            BigDecimal vuelto = BigDecimal.ZERO;

            if ("EFECTIVO".equals(metodo)) {
                if (recibido == null) {
                    recibido = pr.getMontoPagado(); // Pago exacto en efectivo
                }
                if (recibido.compareTo(pr.getMontoPagado()) < 0) {
                    throw new ConflictException("El efectivo recibido no puede ser menor al monto a pagar");
                }
                vuelto = recibido.subtract(pr.getMontoPagado());
            }

            Pago pago = new Pago(turnoActual, metodo, pr.getMontoPagado(), recibido, vuelto, pr.getReferenciaOperacion());
            venta.addPago(pago);

            // Acumular dinero en el turno activo
            turnoCajaService.acumularVentaEnTurno(turnoActual, metodo, pr.getMontoPagado());
        }

        // 7. Asignar correlativo atómico único tras validar todos los pagos (evita saltos y duplicados en Multicaja)
        venta.setNumeroComprobante(receiptSeriesCounterService.nextFormattedNumber(venta.getSerieComprobante()));
        Venta ventaGuardada = ventaRepository.saveAndFlush(venta);

        // 8. Cerrar la comanda y liberar la mesa si aplica
        pedido.setEstado("PAGADO");
        pedidoRepository.save(pedido);

        if (pedido.getMesa() != null) {
            mesaService.liberarMesaForzado(pedido.getMesa().getId(), cajero);
        }

        return ventaGuardada;
    }

    /**
     * Registra un comprobante Venta + Pagos para una orden QR verificada o liquidada,
     * reutilizando el correlativo, cálculo de IGV y acumulados del turno indicado.
     */
    public Venta recordQrOrderSale(Pedido pedido, TurnoCaja turno, Usuario operator, List<ItemPagoRequest> pagos) {
        return recordQrOrderSale(pedido, turno, operator, pagos, false);
    }

    public Venta recordQrOrderSale(Pedido pedido, TurnoCaja turno, Usuario operator,
            List<ItemPagoRequest> pagos, boolean atomicReceipt) {
        return recordQrOrderSale(pedido, turno, operator, pagos, atomicReceipt, null, null, null, null);
    }

    public Venta recordQrOrderSale(Pedido pedido, TurnoCaja turno, Usuario operator,
            List<ItemPagoRequest> pagos, boolean atomicReceipt,
            String tipoComprobante, String documentoCliente, String nombreCliente,
            String direccionCliente) {
        if (pagos == null || (pagos.isEmpty() && pedido.amountToCollect().signum() > 0)) {
            throw new ConflictException("Debe registrar al menos un método de pago para liquidar la orden QR");
        }
        for (ItemPagoRequest pr : pagos) {
            if (pr == null || pr.getMontoPagado() == null || pr.getMontoPagado().signum() <= 0) {
                throw new com.percy.cursos.exception.BadRequestException("Cada monto de pago debe ser mayor a cero");
            }
        }
        BigDecimal credit = pedido.applyReservationCredit();
        BigDecimal totalAdeudado = pedido.getTotalAcumulado().subtract(credit);
        BigDecimal totalPagado = pagos.stream()
                .map(ItemPagoRequest::getMontoPagado)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalPagado.compareTo(totalAdeudado) != 0) {
            throw new ConflictException("El total pagado no coincide con el total de la orden QR");
        }

        String tipo = (tipoComprobante == null || tipoComprobante.isBlank())
                ? "TICKET_VENTA"
                : tipoComprobante.trim().toUpperCase();
        CobrarVentaRequest req = new CobrarVentaRequest();
        req.setTipoComprobante(tipo);
        req.setDocumentoCliente(documentoCliente);
        req.setNombreCliente((nombreCliente != null && !nombreCliente.isBlank())
                ? nombreCliente
                : pedido.getReferenciaCliente());
        req.setDireccionCliente(direccionCliente);
        Venta venta = comprobanteFactory.crear(tipo, req, totalAdeudado);

        venta.setPedido(pedido);
        venta.setUsuario(operator);
        venta.setTurnoCaja(turno);
        venta.setCashRegister(turno.getCashRegister());
        venta.setFechaHoraEmision(LocalDateTime.now());
        venta.setReservationCredit(credit);
        venta.setTotalVenta(totalAdeudado);

        BigDecimal subtotal = totalAdeudado.divide(new BigDecimal("1.18"), 2, RoundingMode.HALF_UP);
        venta.setSubtotal(subtotal);
        venta.setIgv(totalAdeudado.subtract(subtotal));

        for (DetallePedido dp : pedido.getDetalles()) {
            venta.addDetalle(new DetalleVenta(dp.getProducto(), dp.getCantidad(), dp.getPrecioUnitario()));
        }

        for (ItemPagoRequest pr : pagos) {
            String metodo = pr.getMetodoPago() == null ? "" : pr.getMetodoPago().trim().toUpperCase();
            if (!List.of("EFECTIVO", "YAPE", "PLIN", "TARJETA").contains(metodo)) {
                throw new ConflictException("Método de pago no válido: " + pr.getMetodoPago());
            }
            BigDecimal recibido = pr.getMontoRecibido() != null ? pr.getMontoRecibido() : pr.getMontoPagado();
            BigDecimal vuelto = "EFECTIVO".equals(metodo)
                    ? recibido.subtract(pr.getMontoPagado()).max(BigDecimal.ZERO)
                    : BigDecimal.ZERO;
            venta.addPago(new Pago(turno, metodo, pr.getMontoPagado(), recibido, vuelto, pr.getReferenciaOperacion()));
            turnoCajaService.acumularVentaEnTurno(turno, metodo, pr.getMontoPagado());
        }

        String series = venta.getSerieComprobante();
        venta.setNumeroComprobante(atomicReceipt
                ? receiptSeriesCounterService.nextFormattedNumberInTransaction(series)
                : receiptSeriesCounterService.nextFormattedNumber(series));
        return ventaRepository.saveAndFlush(venta);
    }

    /**
     * Registra la venta de entradas en puerta/preventa vinculada al turno abierto del operador.
     */
    public Venta recordTicketSale(
            BigDecimal totalAmount,
            String customerName,
            TurnoCaja turno,
            Usuario operator,
            String paymentMethod,
            BigDecimal cashReceived,
            String operationRef) {
        if (totalAmount == null || totalAmount.signum() <= 0) {
            throw new ConflictException("El monto de venta de entradas debe ser mayor a cero");
        }
        String metodo = paymentMethod == null ? "EFECTIVO" : paymentMethod.trim().toUpperCase();
        if (!List.of("EFECTIVO", "YAPE", "PLIN", "TARJETA").contains(metodo)) {
            throw new ConflictException("Método de pago no válido: " + paymentMethod);
        }

        CobrarVentaRequest req = new CobrarVentaRequest();
        req.setTipoComprobante("TICKET_VENTA");
        req.setNombreCliente(customerName != null ? customerName : "Público Puerta");
        Venta venta = comprobanteFactory.crear("TICKET_VENTA", req, totalAmount);

        venta.setPedido(null);
        venta.setUsuario(operator);
        venta.setTurnoCaja(turno);
        venta.setCashRegister(turno.getCashRegister());
        venta.setFechaHoraEmision(LocalDateTime.now());
        venta.setTotalVenta(totalAmount);

        BigDecimal subtotal = totalAmount.divide(new BigDecimal("1.18"), 2, RoundingMode.HALF_UP);
        venta.setSubtotal(subtotal);
        venta.setIgv(totalAmount.subtract(subtotal));

        BigDecimal recibido = cashReceived != null ? cashReceived : totalAmount;
        if ("EFECTIVO".equals(metodo) && recibido.compareTo(totalAmount) < 0) {
            throw new ConflictException("El efectivo recibido no puede ser menor al total de entradas");
        }
        BigDecimal vuelto = "EFECTIVO".equals(metodo) ? recibido.subtract(totalAmount) : BigDecimal.ZERO;
        venta.addPago(new Pago(turno, metodo, totalAmount, recibido, vuelto, operationRef));
        turnoCajaService.acumularVentaEnTurno(turno, metodo, totalAmount);

        venta.setNumeroComprobante(receiptSeriesCounterService.nextFormattedNumber(venta.getSerieComprobante()));
        return ventaRepository.saveAndFlush(venta);
    }

    /**
     * Anula un comprobante emitido con PIN de Administrador: devuelve el stock, descuenta los pagos
     * del turno abierto, marca la comanda como ANULADO y deja la anulación en la bitácora de auditoría.
     * Solo se permite mientras siga abierto el turno en que se cobró (un turno cerrado ya fue arqueado).
     */
    public Venta anularVenta(Integer ventaId, AnularItemRequest req, String solicitante) {
        Usuario admin = pedidoService.validarPinAdmin(req.getPinAdmin(), solicitante);

        Venta venta = ventaRepository.findByIdForUpdate(ventaId)
                .or(() -> ventaRepository.findById(ventaId))
                .orElseThrow(() -> new ResourceNotFoundException("Comprobante no encontrado con ID: " + ventaId));
        if ("ANULADA".equalsIgnoreCase(venta.getEstado())) {
            throw new ConflictException("El comprobante " + venta.getComprobante() + " ya fue anulado");
        }

        // Multicaja: la venta se revierte en el turno donde se cobró, que debe seguir abierto
        // (un turno cerrado ya fue arqueado y no puede alterarse)
        TurnoCaja turnoVenta = resolveOpenShiftOfSale(venta);

        // 1. Descontar del turno lo cobrado por cada método de pago
        for (Pago pago : venta.getPagos()) {
            turnoCajaService.revertirVentaEnTurno(turnoVenta, pago.getMetodoPago(), pago.getMontoPagado());
        }

        // 2. Devolver el stock solo de lo que no salió físicamente (o de todo si el admin confirma devolución física)
        Pedido pedido = venta.getPedido();
        if (pedido != null) pedido.releaseReservationCredit();
        reponerStockAlAnular(venta, pedido, req.isReponerStockEntregado());

        // 3. La comanda deja de estar pagada; lo que no se entregó sale de la pantalla de barra/cocina
        if (pedido != null) {
            for (DetallePedido dp : pedido.getDetalles()) {
                if (!"ENTREGADO".equalsIgnoreCase(dp.getEstadoPreparacion())) {
                    dp.setEstadoPreparacion("ANULADO");
                }
            }
            pedido.setEstado("ANULADO");
            pedidoRepository.save(pedido);

            // Si la venta correspondía a una orden QR, también se marca su pago QR como rechazado/anulado
            qrOrderPaymentRepository.findByPedidoId(pedido.getId()).ifPresent(qrPayment -> {
                String motivoQr = "Venta anulada: " + req.getMotivo().trim();
                qrPayment.setStatus(QrPaymentStatus.REJECTED);
                qrPayment.setRejectionReason(motivoQr.length() > 200 ? motivoQr.substring(0, 200) : motivoQr);
                qrOrderPaymentRepository.save(qrPayment);
            });
        }

        // 3b. Si la venta correspondía a entradas QR de puerta, se anulan los tickets.
        // Si la entrada ya había sido escaneada (USED), el cliente ya ingresó al local:
        // no se libera cupo ni se descuenta aforo salvo que se registre explícitamente su salida.
        List<IssuedTicket> linkedTickets = issuedTicketRepository.findByVentaId(venta.getId());
        for (IssuedTicket ticket : linkedTickets) {
            if (ticket.getStatus() == IssuedTicketStatus.CANCELLED) {
                continue;
            }
            boolean wasUsed = ticket.getStatus() == IssuedTicketStatus.USED;
            boolean liberarCupoYAforo = !wasUsed || req.isRegistrarSalidaAforo();
            ticket.setStatus(IssuedTicketStatus.CANCELLED);
            issuedTicketRepository.save(ticket);

            TicketTier tier = ticket.getTier();
            if (tier != null && liberarCupoYAforo) {
                int currentSold = tier.getSoldCount() != null ? tier.getSoldCount() : 0;
                tier.setSoldCount(Math.max(0, currentSold - 1));
                ticketTierRepository.save(tier);

                BarEvent event = tier.getEvent();
                if (wasUsed && event != null) {
                    int currentAtt = event.getCurrentAttendance() != null ? event.getCurrentAttendance() : 0;
                    event.setCurrentAttendance(Math.max(0, currentAtt - 1));
                    barEventRepository.save(event);
                }
            }
        }

        // 4. Bitácora de auditoría (pestaña Anulaciones de Personal)
        Anulacion registro = new Anulacion("VENTA", pedido != null ? pedido.getId() : 0, null, null,
                venta.getTotalVenta(), req.getMotivo().trim(), admin, pedidoService.usuarioSolicitante(solicitante));
        registro.setComprobante(venta.getComprobante());
        anulacionRepository.save(registro);

        // 5. El comprobante queda ANULADA con su motivo (no se borra: se conserva el correlativo)
        venta.setEstado("ANULADA");
        venta.setMotivoAnulacion(req.getMotivo().trim());
        venta.setFechaHoraAnulacion(LocalDateTime.now());
        venta.setAnuladaPor(admin);
        return ventaRepository.save(venta);
    }

    private void reponerStockAlAnular(Venta venta, Pedido pedido, boolean reponerEntregados) {
        if (pedido != null) {
            for (DetallePedido dp : pedido.getDetalles()) {
                String estado = dp.getEstadoPreparacion();
                if ("ANULADO".equalsIgnoreCase(estado)) {
                    continue;
                }
                if ("ENTREGADO".equalsIgnoreCase(estado) && !reponerEntregados) {
                    continue;
                }
                reponerStockProducto(dp.getProducto(), dp.getCantidad());
            }
            return;
        }
        for (DetalleVenta dv : venta.getDetalles()) {
            reponerStockProducto(dv.getProducto(), dv.getCantidad());
        }
    }

    private void reponerStockProducto(Producto producto, int cantidad) {
        if (producto == null || cantidad <= 0) {
            return;
        }
        producto.moverExistencias(cantidad);
        productoRepository.save(producto);
    }

    // Turno único (y abierto) en que se registraron todos los pagos de la venta; 409 en otro caso
    private TurnoCaja resolveOpenShiftOfSale(Venta venta) {
        TurnoCaja turno;
        if (venta.getPagos().isEmpty()) {
            boolean legCreditSale = venta.getTotalVenta() != null
                    && venta.getTotalVenta().compareTo(BigDecimal.ZERO) == 0
                    && venta.getReservationCredit() != null
                    && venta.getReservationCredit().compareTo(BigDecimal.ZERO) > 0;
            turno = legCreditSale ? venta.getTurnoCaja() : null;
            if (turno == null || !turno.isOpen()) {
                throw new ConflictException("Solo se pueden anular comprobantes del turno de caja abierto; "
                        + venta.getComprobante() + " pertenece a un turno ya cerrado");
            }
        } else {
            List<TurnoCaja> turnos = venta.getPagos().stream()
                    .map(Pago::getTurnoCaja)
                    .filter(t -> t != null)
                    .distinct()
                    .toList();
            boolean pagosSinTurno = venta.getPagos().stream().anyMatch(p -> p.getTurnoCaja() == null);
            if (turnos.size() != 1 || pagosSinTurno || !turnos.get(0).isOpen()) {
                throw new ConflictException("Solo se pueden anular comprobantes del turno de caja abierto; "
                        + venta.getComprobante() + " pertenece a un turno ya cerrado");
            }
            turno = turnos.get(0);
        }

        // QA-019: Las ventas de CAJA-DIGITAL solo pueden anularse dentro de la jornada operativa vigente (corte 06:00 Lima)
        boolean isDigital = turno.getCashRegister() != null
                && CashRegisterBootstrapService.DIGITAL_REGISTER_CODE.equals(turno.getCashRegister().getCode());
        if (isDigital && venta.getFechaHoraEmision() != null) {
            LocalDateTime nowLima = LocalDateTime.now(ZoneId.of("America/Lima"));
            LocalDateTime jornadaInicio = nowLima.toLocalTime().isBefore(LocalTime.of(6, 0))
                    ? nowLima.toLocalDate().minusDays(1).atTime(6, 0)
                    : nowLima.toLocalDate().atTime(6, 0);
            if (venta.getFechaHoraEmision().isBefore(jornadaInicio)) {
                throw new ConflictException("No se pueden anular comprobantes digitales de jornadas anteriores a la actual ("
                        + venta.getComprobante() + ").");
            }
        }
        return turno;
    }
}
