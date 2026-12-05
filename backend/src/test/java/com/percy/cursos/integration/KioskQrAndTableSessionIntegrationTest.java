package com.percy.cursos.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.QrOrderPayment;
import com.percy.cursos.model.QrPaymentStatus;
import com.percy.cursos.model.ReceiptSeriesCounter;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.ReceiptSeriesCounterRepository;
import com.percy.cursos.repository.VentaRepository;
import com.percy.cursos.repository.WaiterHandoverRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.UsuarioRepository;

/**
 * Pruebas de integración de la Fase 2 (Kiosco QR en mesa, captura antifraude y asignación atómica de mozos).
 */
@SpringBootTest
@AutoConfigureMockMvc
class KioskQrAndTableSessionIntegrationTest {

    private static final String SECOND_WAITER = "mesero_qr_2";
    private static final String SECOND_WAITER_PASS = "meseroQr123";
    private static final byte[] PNG_BYTES = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52};

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MesaRepository mesaRepository;

    @Autowired
    private ProductoRepository productoRepository;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private QrOrderPaymentRepository qrPayments;

    @Autowired
    private WaiterHandoverRepository handovers;

    @Autowired
    private VentaRepository sales;

    @Autowired
    private ReceiptSeriesCounterRepository receiptCounters;

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private String adminToken;
    private String waiter1Token;
    private String waiter2Token;
    private String cashierToken;

    @BeforeEach
    void setup() throws Exception {
        if (usuarioRepository.findByUsername(SECOND_WAITER).isEmpty()) {
            usuarioRepository.save(new Usuario("Segundo Mesero QR", SECOND_WAITER, passwordEncoder.encode(SECOND_WAITER_PASS), null, "ROLE_MESERO"));
        }
        adminToken = login("admin", "admin123");
        waiter1Token = login("mesero1", "mesero123");
        waiter2Token = login(SECOND_WAITER, SECOND_WAITER_PASS);
        cashierToken = login("cajero1", "caja123");
    }

    @AfterEach
    void cleanupOpenShifts() throws Exception {
        String regRes = mvc.perform(get("/api/v1/cash-registers")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        JsonNode registers = mapper.readTree(regRes);
        for (JsonNode r : registers) {
            if (r.path("virtualChannel").asBoolean(false) || !r.path("occupied").asBoolean(false)) {
                continue;
            }
            int shiftId = r.get("currentShiftId").asInt();
            mvc.perform(post("/api/v1/caja/cerrar")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"shiftId\":" + shiftId + ",\"conteoEfectivoCiego\":0,\"forzarCierre\":true}"));
        }
    }

    @Test
    @DisplayName("1. Kiosco QR: pago digital con captura, bloqueo de código repetido y reclamo atómico de mozo")
    void digitalOrderClaimAndDuplicateOperationBlock() throws Exception {
        Mesa mesa = createFreeTestTable("QR-T1-" + UUID.randomUUID().toString().substring(0, 6));
        Producto producto = productoRepository.findByDisponibleTrue().stream()
                .filter(p -> p.getStockActual() != null && p.getStockActual() >= 5)
                .findFirst()
                .orElseThrow();

        // 1. Carga pública del kiosco sin JWT
        mvc.perform(get("/api/v1/public/kiosk/" + mesa.getQrToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tableNumber").value(mesa.getNumeroMesa()))
                .andExpect(jsonPath("$.qrEnabled").value(true));

        // 2. Envío de 1ra orden 100% DIGITAL con captura PNG válida
        String opCode = "YAPE-" + UUID.randomUUID().toString().substring(0, 8);
        String orderJson = "{\"items\":[{\"productId\":" + producto.getId() + ",\"quantity\":1,\"notes\":\"sin hielo\"}],"
                + "\"paymentMode\":\"DIGITAL\",\"digitalChannel\":\"YAPE\","
                + "\"payerName\":\"Luis Cliente\",\"operationCode\":\"" + opCode + "\"}";

        MockMultipartFile orderPart = new MockMultipartFile("order", "", "application/json", orderJson.getBytes());
        MockMultipartFile receiptPart = new MockMultipartFile("receipt", "yape.png", "image/png", PNG_BYTES);

        String createdBody = mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                        .file(orderPart)
                        .file(receiptPart))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentStatus").value("PENDING_DIGITAL_VERIFY"))
                .andExpect(jsonPath("$.orderStatus").value("AWAITING_PAYMENT_VERIFY"))
                .andReturn().getResponse().getContentAsString();

        JsonNode created = mapper.readTree(createdBody);
        int sessionId = created.get("sessionId").asInt();
        int firstOrderId = created.get("orderId").asInt();

        mvc.perform(get("/api/v1/pedidos/barra/fifo").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].pedidoId", Matchers.not(Matchers.hasItem(firstOrderId))));

        String heldOrder = mvc.perform(get("/api/v1/pedidos/" + firstOrderId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int heldItemId = mapper.readTree(heldOrder).get("detalles").get(0).get("id").asInt();
        mvc.perform(patch("/api/v1/pedidos/detalles/" + heldItemId + "/estado")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estadoPreparacion\":\"PENDIENTE\"}"))
                .andExpect(status().isConflict());

        // 3. Candado anti-voucher repetido: mismo operationCode debe devolver 409 Conflict
        mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", orderJson.getBytes()))
                        .file(new MockMultipartFile("receipt", "yape2.png", "image/png", PNG_BYTES)))
                .andExpect(status().isConflict());

        // 4. Primer mozo reclama la mesa; segundo mozo recibe 409 Conflict
        mvc.perform(post("/api/v1/table-sessions/" + sessionId + "/claim")
                        .header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.assignedWaiterName").value("Carlos Mesero"));

        mvc.perform(post("/api/v1/table-sessions/" + sessionId + "/claim")
                        .header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isConflict());

        // 5. Verificar voucher digital libera la orden al KDS y crea la venta en CAJA-DIGITAL
        String pendingBody = mvc.perform(get("/api/v1/qr-orders/pending")
                        .header("Authorization", "Bearer " + cashierToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode pendingList = mapper.readTree(pendingBody);
        int qrPaymentId = -1;
        String receiptUrl = null;
        for (JsonNode q : pendingList) {
            if (q.get("orderId").asInt() == created.get("orderId").asInt()) {
                qrPaymentId = q.get("qrPaymentId").asInt();
                receiptUrl = q.get("receiptUrl").asText();
            }
        }
        assertNotNull(receiptUrl);

        // Captura accesible con JWT de personal
        mvc.perform(get(receiptUrl).header("Authorization", "Bearer " + cashierToken))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/qr-orders/" + qrPaymentId + "/verify-digital")
                        .header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/qr-orders/" + qrPaymentId + "/verify-digital")
                        .header("Authorization", "Bearer " + cashierToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("VERIFIED_AND_SETTLED"))
                .andExpect(jsonPath("$.orderStatus").value("PAGADO"));

        mvc.perform(get("/api/v1/pedidos/barra/fifo").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].pedidoId", Matchers.hasItem(firstOrderId)));

        // 6. Segunda ronda QR en la misma mesa queda automáticamente vinculada a Carlos Mesero
        String opCode2 = "YAPE-" + UUID.randomUUID().toString().substring(0, 8);
        String orderJson2 = "{\"items\":[{\"productId\":" + producto.getId() + ",\"quantity\":1}],"
                + "\"paymentMode\":\"DIGITAL\",\"digitalChannel\":\"YAPE\","
                + "\"payerName\":\"Luis Cliente\",\"operationCode\":\"" + opCode2 + "\"}";

        String round2Body = mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", orderJson2.getBytes()))
                        .file(new MockMultipartFile("receipt", "yape3.png", "image/png", PNG_BYTES)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sessionId").value(sessionId))
                .andExpect(jsonPath("$.assignedWaiterName").value("Carlos Mesero"))
                .andReturn().getResponse().getContentAsString();

        int round2OrderId = mapper.readTree(round2Body).get("orderId").asInt();
        assertWaiterPendingOrder(waiter1Token, round2OrderId, true);
        assertWaiterPendingOrder(waiter2Token, round2OrderId, false);

        Usuario secondWaiter = usuarioRepository.findByUsername(SECOND_WAITER).orElseThrow();
        mvc.perform(post("/api/v1/table-sessions/" + sessionId + "/reassign")
                        .param("waiterId", secondWaiter.getId().toString())
                        .header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedWaiterId").value(secondWaiter.getId()));
        assertWaiterPendingOrder(waiter1Token, round2OrderId, false);
        assertWaiterPendingOrder(waiter2Token, round2OrderId, true);

        String pending2 = mvc.perform(get("/api/v1/qr-orders/pending")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        for (JsonNode q : mapper.readTree(pending2)) {
            if (q.get("orderId").asInt() == round2OrderId) {
                mvc.perform(post("/api/v1/qr-orders/" + q.get("qrPaymentId").asInt() + "/reject")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"Prueba finalizada\"}"))
                        .andExpect(status().isOk());
            }
        }

        mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", orderJson2.getBytes()))
                        .file(new MockMultipartFile("receipt", "yape-repetido.png", "image/png", PNG_BYTES)))
                .andExpect(status().isConflict());

        // 7. Cerrar sesión de mesa
        mvc.perform(post("/api/v1/table-sessions/" + sessionId + "/close")
                        .header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
        assertEquals("LIBRE", mesaRepository.findById(mesa.getId()).orElseThrow().getEstado());
    }

    @Test
    @DisplayName("Turno de mozo y rendición atómica con arqueo de caja")
    void waiterCashHandoverIsAtomicAndReceivedOnce() throws Exception {
        Mesa mesa = createFreeTestTable("QR-T2-" + UUID.randomUUID().toString().substring(0, 6));
        Producto producto = productoRepository.findByDisponibleTrue().stream()
                .filter(p -> p.getStockActual() != null && p.getStockActual() >= 5)
                .findFirst()
                .orElseThrow();

        // Pedido CASH desde QR
        String cashOrderJson = "{\"items\":[{\"productId\":" + producto.getId() + ",\"quantity\":1}],"
                + "\"paymentMode\":\"CASH\",\"cashReceived\":"
                + producto.getPrecioVenta().add(BigDecimal.TEN) + "}";
        String createdBody = mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", cashOrderJson.getBytes())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentStatus").value("PENDING_WAITER_CASH"))
                .andReturn().getResponse().getContentAsString();
        JsonNode created = mapper.readTree(createdBody);
        int orderId = created.get("orderId").asInt();
        int sessionId = created.get("sessionId").asInt();

        // Buscar qrPaymentId
        int qrPaymentId = findQrPaymentId(orderId);

        String collectUrl = "/api/v1/qr-orders/" + qrPaymentId + "/collect-cash";
        mvc.perform(post(collectUrl).header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isConflict());

        String openUrl = "/api/v1/waiter-shifts/open";
        String opened = mvc.perform(post(openUrl).header("Authorization", "Bearer " + waiter1Token)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.openingFloat").value(0))
                .andReturn().getResponse().getContentAsString();
        int shiftId = mapper.readTree(opened).get("id").asInt();
        String shiftUrl = "/api/v1/waiter-shifts/" + shiftId;

        mvc.perform(post(openUrl).header("Authorization", "Bearer " + waiter1Token)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());
        mvc.perform(post(collectUrl).header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isConflict());

        String openedCashierShift = mvc.perform(post("/api/v1/caja/abrir")
                        .header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fondoInicial\":100.00}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int cashierShiftId = mapper.readTree(openedCashierShift).get("id").asInt();

        mvc.perform(post(shiftUrl + "/float").header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"openingFloat\":10.00}"))
                .andExpect(status().isNoContent());
        mvc.perform(post(collectUrl).header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("COLLECTED_BY_WAITER"))
                .andExpect(jsonPath("$.orderStatus").value("PENDIENTE"));

        mvc.perform(get("/api/v1/waiter-shifts/me").header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shift.id").value(shiftId))
                .andExpect(jsonPath("$.shift.expectedCash").doesNotExist())
                .andExpect(jsonPath("$.shift.difference").doesNotExist())
                .andExpect(jsonPath("$.orders[0].orderId").value(orderId));
        mvc.perform(get("/api/v1/waiter-shifts/me").header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shift").doesNotExist())
                .andExpect(jsonPath("$.orders").isEmpty());

        String secondOrder = mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", cashOrderJson.getBytes())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int secondQrId = findQrPaymentId(mapper.readTree(secondOrder).get("orderId").asInt());
        mvc.perform(post("/api/v1/qr-orders/" + secondQrId + "/collect-cash")
                        .header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk());

        BigDecimal salesCash = producto.getPrecioVenta().multiply(BigDecimal.valueOf(2));
        String count = "{\"countedCash\":30.00,\"denominations\":{\"10\":3}}";
        mvc.perform(post(shiftUrl + "/close").header("Authorization", "Bearer " + waiter2Token)
                        .contentType(MediaType.APPLICATION_JSON).content(count))
                .andExpect(status().isForbidden());
        mvc.perform(post(shiftUrl + "/close").header("Authorization", "Bearer " + waiter1Token)
                        .contentType(MediaType.APPLICATION_JSON).content(count))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_HANDOVER"))
                .andExpect(jsonPath("$.difference").value(BigDecimal.valueOf(20).subtract(salesCash).doubleValue()));

        mvc.perform(post("/api/v1/qr-orders/" + qrPaymentId + "/settle-cash")
                        .header("Authorization", "Bearer " + cashierToken))
                .andExpect(status().isConflict());
        String pendingUrl = "/api/v1/waiter-shifts/pending-handover";
        mvc.perform(get(pendingUrl).header("Authorization", "Bearer " + cashierToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", Matchers.hasItem(shiftId)));
        mvc.perform(get(pendingUrl).header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isForbidden());

        String receiveUrl = shiftUrl + "/receive";
        mvc.perform(post(receiveUrl).header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());

        // La segunda orden se liquida primero. Se invalida la primera para probar la reversión del lote.
        long handoversBefore = handovers.count();
        long salesBefore = sales.count();
        var ticketCounterBefore = receiptCounters.findById("T001").map(ReceiptSeriesCounter::getLastNumber);
        QrOrderPayment first = qrPayments.findById(qrPaymentId).orElseThrow();
        BigDecimal originalAmount = first.getCashAmount();
        first.setCashAmount(originalAmount.add(BigDecimal.ONE));
        qrPayments.save(first);
        mvc.perform(post(receiveUrl).header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());
        assertEquals(handoversBefore, handovers.count());
        assertEquals(salesBefore, sales.count());
        assertEquals(ticketCounterBefore, receiptCounters.findById("T001").map(ReceiptSeriesCounter::getLastNumber));
        assertEquals(QrPaymentStatus.COLLECTED_BY_WAITER, qrPayments.findById(secondQrId).orElseThrow().getStatus());
        mvc.perform(get(pendingUrl).header("Authorization", "Bearer " + cashierToken))
                .andExpect(jsonPath("$[*].id", Matchers.hasItem(shiftId)));
        QrOrderPayment corrected = qrPayments.findById(qrPaymentId).orElseThrow();
        corrected.setCashAmount(originalAmount);
        qrPayments.save(corrected);

        CyclicBarrier start = new CyclicBarrier(2);
        Callable<Integer> receive = () -> {
            start.await(5, TimeUnit.SECONDS);
            return mvc.perform(post(receiveUrl).header("Authorization", "Bearer " + cashierToken)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andReturn().getResponse().getStatus();
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(receive);
            var right = executor.submit(receive);
            assertEquals(List.of(200, 409), List.of(left.get(15, TimeUnit.SECONDS),
                    right.get(15, TimeUnit.SECONDS)).stream().sorted().toList());
        }
        assertEquals(handoversBefore + 1, handovers.count());
        assertEquals(salesBefore + 2, sales.count());
        assertEquals(QrPaymentStatus.VERIFIED_AND_SETTLED, qrPayments.findById(qrPaymentId).orElseThrow().getStatus());
        assertEquals(QrPaymentStatus.VERIFIED_AND_SETTLED, qrPayments.findById(secondQrId).orElseThrow().getStatus());

        mvc.perform(post("/api/v1/caja/cerrar")
                        .header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shiftId\":" + cashierShiftId + ",\"forzarCierre\":true,\"conteoEfectivoCiego\":120.00}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.diferencia").value(0));

        String reopened = mvc.perform(post(openUrl).header("Authorization", "Bearer " + waiter1Token)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int emptyShiftId = mapper.readTree(reopened).get("id").asInt();
        String forceUrl = "/api/v1/waiter-shifts/" + emptyShiftId + "/force-close";
        String forceBody = mapper.createObjectNode().put("reason", "Turno abierto por error")
                .put("adminPin", usuarioRepository.findByUsername("admin").orElseThrow().getPin()).toString();
        mvc.perform(post(forceUrl).header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON).content(forceBody))
                .andExpect(status().isForbidden());
        mvc.perform(post(forceUrl).header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(forceBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FORCE_CLOSED"));
    }

    @Test
    @DisplayName("3. Aislamiento POS vs QR: múltiples órdenes QR conviven con comanda POS sin HTTP 500 y protegen HOLD")
    void multipleQrOrdersCoexistWithPosOrderWithout500AndProtectHold() throws Exception {
        Mesa mesa = createFreeTestTable("QR-T3-" + UUID.randomUUID().toString().substring(0, 6));
        Producto producto = productoRepository.findByDisponibleTrue().stream()
                .filter(p -> p.getStockActual() != null && p.getStockActual() >= 5)
                .findFirst()
                .orElseThrow();
        int initialStock = producto.getStockActual();

        // Abrir turno en CAJA-01
        mvc.perform(post("/api/v1/caja/abrir")
                        .header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fondoInicial\":100.00}"))
                .andExpect(status().isCreated());

        // 1. Cliente envía DOS órdenes QR simultáneas en la misma mesa (ambas quedan en HOLD)
        String qrPayload = "{\"items\":[{\"productId\":" + producto.getId() + ",\"quantity\":1}],\"paymentMode\":\"CASH\",\"cashReceived\":50.00}";
        String qr1Body = mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", qrPayload.getBytes())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String qr2Body = mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", qrPayload.getBytes())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        int qrOrder1Id = mapper.readTree(qr1Body).get("orderId").asInt();
        int qrOrder2Id = mapper.readTree(qr2Body).get("orderId").asInt();

        // 2. Consultar comanda POS activa de la mesa devuelve 404 (NO HTTP 500)
        mvc.perform(get("/api/v1/pedidos/mesa/" + mesa.getId() + "/activa")
                        .header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isNotFound());

        // 3. No se puede cobrar ni cancelar una orden QR desde los endpoints POS tradicionales
        String cobrarQrJson = "{\"pedidoId\":" + qrOrder1Id + ",\"tipoComprobante\":\"TICKET_VENTA\","
                + "\"pagos\":[{\"metodoPago\":\"EFECTIVO\",\"montoPagado\":" + producto.getPrecioVenta() + ",\"montoRecibido\":50.00}]}";
        mvc.perform(post("/api/v1/ventas/cobrar")
                        .header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cobrarQrJson))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/pedidos/" + qrOrder1Id + "/cancelar")
                        .header("Authorization", "Bearer " + waiter1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pinAdmin\":\"1111\",\"motivo\":\"Intento cancelar QR por POS\"}"))
                .andExpect(status().isConflict());

        // El stock no debe haberse inflado ni descontado por los intentos bloqueados
        assertEquals(initialStock, productoRepository.findById(producto.getId()).orElseThrow().getStockActual());

        // Tampoco se puede mover un ítem HOLD en el KDS
        String qrOrder1Detail = mvc.perform(get("/api/v1/pedidos/" + qrOrder1Id)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int holdDetalleId = mapper.readTree(qrOrder1Detail).get("detalles").get(0).get("id").asInt();
        mvc.perform(patch("/api/v1/pedidos/detalles/" + holdDetalleId + "/estado")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estadoPreparacion\":\"PENDIENTE\"}"))
                .andExpect(status().isConflict());

        // 4. Un mozo SÍ puede crear una comanda POS tradicional en la misma mesa sin HTTP 500
        String posOrderJson = "{\"mesaId\":" + mesa.getId() + ",\"tipoPedido\":\"MESA\",\"numeroComensales\":2,"
                + "\"items\":[{\"productoId\":" + producto.getId() + ",\"cantidad\":1}]}";
        String posBody = mvc.perform(post("/api/v1/pedidos")
                        .header("Authorization", "Bearer " + waiter1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(posOrderJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int posOrderId = mapper.readTree(posBody).get("id").asInt();

        // 5. GET /activa devuelve exactamente la comanda POS (no choca con las 2 órdenes QR)
        mvc.perform(get("/api/v1/pedidos/mesa/" + mesa.getId() + "/activa")
                        .header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(posOrderId));

        // 6. Al cobrar la comanda POS, la mesa permanece OCUPADA porque aún hay órdenes QR pendientes
        String cobrarPosJson = "{\"pedidoId\":" + posOrderId + ",\"tipoComprobante\":\"TICKET_VENTA\","
                + "\"pagos\":[{\"metodoPago\":\"EFECTIVO\",\"montoPagado\":" + producto.getPrecioVenta() + ",\"montoRecibido\":50.00}]}";
        mvc.perform(post("/api/v1/ventas/cobrar")
                        .header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cobrarPosJson))
                .andExpect(status().isCreated());
        assertEquals("OCUPADA", mesaRepository.findById(mesa.getId()).orElseThrow().getEstado());

        // Limpiar las 2 órdenes QR: waiter1 reclama la sesión, waiter2 queda bloqueado al intentar cobrar en mesa ajena (409)
        int qrPay1Id = findQrPaymentId(qrOrder1Id);
        int qrPay2Id = findQrPaymentId(qrOrder2Id);
        int sessionId3 = mapper.readTree(qr1Body).get("sessionId").asInt();
        mvc.perform(post("/api/v1/table-sessions/" + sessionId3 + "/claim")
                        .header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk());

        // Otro mozo NO puede confirmar cobro ni rechazar en una mesa ya asignada a waiter1
        mvc.perform(post("/api/v1/qr-orders/" + qrPay1Id + "/collect-cash")
                        .header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/qr-orders/" + qrPay1Id + "/reject")
                        .header("Authorization", "Bearer " + waiter2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Intento de otro mozo\"}"))
                .andExpect(status().isForbidden());

        for (int qrPayId : new int[] {qrPay1Id, qrPay2Id}) {
            mvc.perform(post("/api/v1/qr-orders/" + qrPayId + "/reject")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"Cierre de prueba\"}"))
                    .andExpect(status().isOk());
        }
    }

    private void assertWaiterPendingOrder(String token, int orderId, boolean visible) throws Exception {
        mvc.perform(get("/api/v1/qr-orders/pending").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].orderId", visible
                        ? Matchers.hasItem(orderId) : Matchers.not(Matchers.hasItem(orderId))));
    }

    private int findQrPaymentId(int orderId) throws Exception {
        String pendingBody = mvc.perform(get("/api/v1/qr-orders/pending")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        for (JsonNode q : mapper.readTree(pendingBody)) {
            if (q.get("orderId").asInt() == orderId) {
                return q.get("qrPaymentId").asInt();
            }
        }
        throw new IllegalStateException("No se encontró qrPaymentId para orden " + orderId);
    }

    private Mesa createFreeTestTable(String name) {
        Mesa mesa = new Mesa(name, 4, "LIBRE");
        mesa.setQrToken(UUID.randomUUID().toString());
        mesa.setQrEnabled(true);
        return mesaRepository.save(mesa);
    }

    private String login(String user, String pass) throws Exception {
        String res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + user + "\",\"password\":\"" + pass + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(res).get("token").asText();
    }
}
