package com.percy.cursos.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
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
import com.percy.cursos.model.ReceiptSeriesCounter;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.VentaRepository;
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
    private VentaRepository sales;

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
    void scansShareAnOccupiedTableUntilAWaiterReleasesIt() throws Exception {
        Mesa mesa = createFreeTestTable("QR-" + UUID.randomUUID().toString().substring(0, 6));
        String entry = "/api/v1/public/kiosk/entry/" + mesa.getQrToken();
        String response = mvc.perform(post(entry)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = mapper.readTree(response).get("sessionToken").asText();
        assertFalse(token.isBlank());
        mvc.perform(post(entry)).andExpect(status().isOk()).andExpect(jsonPath("$.sessionToken").value(token));
        assertEquals("OCUPADA", mesaRepository.findById(mesa.getId()).orElseThrow().getEstado());
        mvc.perform(post("/api/v1/mesas/" + mesa.getId() + "/liberar").header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("LIBRE"));
        mvc.perform(get("/api/v1/public/kiosk/s/" + token)).andExpect(status().isGone());
    }

    @Test
    @DisplayName("1. Kiosco QR: pago digital con captura, bloqueo de código repetido y reclamo atómico de mozo")
    void digitalOrderClaimAndDuplicateOperationBlock() throws Exception {
        Mesa mesa = createFreeTestTable("QR-T1-" + UUID.randomUUID().toString().substring(0, 6));
        Producto producto = productoRepository.findByDisponibleTrue().stream()
                .filter(p -> p.getStockActual() != null && p.getStockActual() >= 5)
                .filter(p -> p.getRequiresPreparation() && "BARRA".equals(p.getCategoria().getEstacion()))
                .findFirst()
                .orElseThrow();
        String waiterName = usuarioRepository.findByUsername("mesero1").orElseThrow().getNombreCompleto();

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
                .andExpect(jsonPath("$.assignedWaiterName").value(waiterName));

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

        mvc.perform(get(receiptUrl).header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk());
        mvc.perform(get(receiptUrl).header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isForbidden());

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

        // 6. La segunda ronda queda vinculada al mozo que reclamó la mesa
        String opCode2 = "YAPE-" + UUID.randomUUID().toString().substring(0, 8);
        String orderJson2 = "{\"items\":[{\"productId\":" + producto.getId() + ",\"quantity\":1}],"
                + "\"paymentMode\":\"DIGITAL\",\"digitalChannel\":\"YAPE\","
                + "\"payerName\":\"Luis Cliente\",\"operationCode\":\"" + opCode2 + "\"}";

        String round2Body = mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", orderJson2.getBytes()))
                        .file(new MockMultipartFile("receipt", "yape3.png", "image/png", PNG_BYTES)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sessionId").value(sessionId))
                .andExpect(jsonPath("$.assignedWaiterName").value(waiterName))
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

        // Solo el nuevo responsable puede cerrar la sesión después de la reasignación.
        mvc.perform(post("/api/v1/table-sessions/" + sessionId + "/close")
                        .header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isForbidden());
        String item = "/api/v1/pedidos/detalles/" + heldItemId;
        String table = "/api/v1/pedidos/mesa/" + mesa.getId();
        String release = "/api/v1/mesas/" + mesa.getId() + "/liberar";
        for (String state : List.of("EN_PREPARACION", "LISTO")) {
            mvc.perform(patch(item + "/estado").header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(java.util.Map.of("estadoPreparacion", state))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.estadoPreparacion").value(state));
        }
        mvc.perform(post(release).header("Authorization", "Bearer " + waiter2Token)).andExpect(status().isConflict());
        mvc.perform(patch(item + "/recoger").header("Authorization", "Bearer " + waiter1Token)).andExpect(status().isForbidden());
        mvc.perform(patch(table + "/recoger-listos").header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].estadoPreparacion").value("RECOGIDO"));
        mvc.perform(patch(item + "/recoger").header("Authorization", "Bearer " + waiter2Token)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/pedidos/barra/fifo").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", Matchers.not(Matchers.hasItem(heldItemId))));
        mvc.perform(get("/api/v1/pedidos/servicio/cola").header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", Matchers.hasItem(heldItemId)));
        mvc.perform(post(release).header("Authorization", "Bearer " + waiter2Token)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/table-sessions/" + sessionId + "/close").header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isConflict());
        mvc.perform(patch(table + "/entregar-recogidos").header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isForbidden());
        mvc.perform(patch(table + "/entregar-recogidos").header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].estadoPreparacion").value("ENTREGADO"));
        for (String queue : List.of("barra/fifo", "servicio/cola")) {
            mvc.perform(get("/api/v1/pedidos/" + queue).header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", Matchers.not(Matchers.hasItem(heldItemId))));
        }
        mvc.perform(post("/api/v1/table-sessions/" + sessionId + "/close")
                        .header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
        assertEquals("LIBRE", mesaRepository.findById(mesa.getId()).orElseThrow().getEstado());
    }

    @Test
    @DisplayName("El mozo cobra una orden QR y cierra su turno sin caja física")
    void waiterCanChargeQrAndCloseWithoutCashier() throws Exception {
        Mesa mesa = createFreeTestTable("QR-DIRECT-" + UUID.randomUUID().toString().substring(0, 6));
        Producto reference = productoRepository.findByDisponibleTrue().stream().findFirst().orElseThrow();
        Producto product = productoRepository.save(new Producto(reference.getCategoria(),
                "Bebida embotellada QR " + UUID.randomUUID(), BigDecimal.valueOf(12),
                BigDecimal.valueOf(4), 10, 2, false));
        String orderJson = "{\"items\":[{\"productId\":" + product.getId() + ",\"quantity\":1}],"
                + "\"paymentMode\":\"CASH\",\"cashReceived\":20}";
        String body = mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", orderJson.getBytes())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int orderId = mapper.readTree(body).path("orderId").asInt();
        String collect = "/api/v1/qr-orders/" + findQrPaymentId(orderId) + "/collect-cash";
        mvc.perform(post(collect).header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isConflict());
        String shiftBody = mvc.perform(post("/api/v1/waiter-shifts/open")
                        .header("Authorization", "Bearer " + waiter1Token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"openingFloat\":10}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int shiftId = mapper.readTree(shiftBody).path("id").asInt();

        mvc.perform(post(collect).header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("VERIFIED_AND_SETTLED"))
                .andExpect(jsonPath("$.orderStatus").value("PAGADO"));
        mvc.perform(post(collect).header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/waiter-shifts/me").header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sales.count").value(1))
                .andExpect(jsonPath("$.sales.byMethod.EFECTIVO").value(12));
        mvc.perform(get("/api/v1/waiter-shifts/me").header("Authorization", "Bearer " + waiter2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sales.count").value(0));

        String close = "/api/v1/waiter-shifts/" + shiftId + "/close";
        String count = "{\"countedCash\":22,\"denominations\":{\"20\":1,\"2\":1}}";
        mvc.perform(post(close).header("Authorization", "Bearer " + waiter2Token)
                        .contentType(MediaType.APPLICATION_JSON).content(count))
                .andExpect(status().isForbidden());
        mvc.perform(post(close).header("Authorization", "Bearer " + waiter1Token)
                        .contentType(MediaType.APPLICATION_JSON).content(count))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.difference").value(0));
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

        // El stock quedó reservado por las 2 órdenes QR (initialStock - 2) y no se altera por intentos bloqueados
        assertEquals(initialStock - 2, productoRepository.findById(producto.getId()).orElseThrow().getStockActual());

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

    @Test
    @DisplayName("6. Kiosco QR reserva la última unidad al pedir y rechaza monto digital desactualizado")
    void qrOrderReservesLastUnitAndRejectsStaleDigitalAmount() throws Exception {
        Mesa mesa = createFreeTestTable("QR-LAST-" + UUID.randomUUID().toString().substring(0, 5));
        Producto producto = productoRepository.findByDisponibleTrue().stream().findFirst().orElseThrow();
        int originalStock = producto.getStockActual();
        boolean originalAvailable = Boolean.TRUE.equals(producto.getDisponible());
        java.math.BigDecimal originalPrice = producto.getPrecioVenta();

        try {
            producto.setStockActual(1);
            producto.setDisponible(true);
            producto.setPrecioVenta(new java.math.BigDecimal("20.00"));
            productoRepository.saveAndFlush(producto);

            MockMultipartFile receipt = new MockMultipartFile(
                    "receipt", "yape.png", "image/png", PNG_BYTES);

            // 1. Cliente vio S/ 15 pero el precio subió a S/ 20 -> 409 Conflict sin reservar stock
            String staleOrderJson = "{\"items\":[{\"productId\":" + producto.getId() + ",\"quantity\":1}],"
                    + "\"paymentMode\":\"DIGITAL\",\"digitalChannel\":\"YAPE\",\"digitalAmount\":15.00,"
                    + "\"payerName\":\"Cliente\",\"operationCode\":\"OP-STALE-1\"}";
            mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                            .file(new MockMultipartFile("order", "", "application/json", staleOrderJson.getBytes()))
                            .file(receipt))
                    .andExpect(status().isConflict());
            assertEquals(1, productoRepository.findById(producto.getId()).orElseThrow().getStockActual());

            // 2. Cliente envía con el monto vigente S/ 20 -> 201 Created y reserva la última unidad (stock=0)
            String validOrderJson = "{\"items\":[{\"productId\":" + producto.getId() + ",\"quantity\":1}],"
                    + "\"paymentMode\":\"DIGITAL\",\"digitalChannel\":\"YAPE\",\"digitalAmount\":20.00,"
                    + "\"payerName\":\"Cliente\",\"operationCode\":\"OP-LAST-1\"}";
            String createdBody = mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                            .file(new MockMultipartFile("order", "", "application/json", validOrderJson.getBytes()))
                            .file(receipt))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();

            Producto afterReserve = productoRepository.findById(producto.getId()).orElseThrow();
            assertEquals(0, afterReserve.getStockActual());
            assertFalse(Boolean.TRUE.equals(afterReserve.getDisponible()));

            // 3. Un segundo pedido por el mismo producto ya no encuentra stock -> 409 Conflict
            String secondOrderJson = "{\"items\":[{\"productId\":" + producto.getId() + ",\"quantity\":1}],"
                    + "\"paymentMode\":\"CASH\"}";
            mvc.perform(multipart("/api/v1/public/kiosk/" + mesa.getQrToken() + "/orders")
                            .file(new MockMultipartFile("order", "", "application/json", secondOrderJson.getBytes())))
                    .andExpect(status().isConflict());

            // 4. Al rechazar la orden QR, se devuelve el stock reservado
            int qrPaymentId = findQrPaymentId(mapper.readTree(createdBody).get("orderId").asInt());
            mvc.perform(post("/api/v1/qr-orders/" + qrPaymentId + "/reject")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"Voucher inválido\"}"))
                    .andExpect(status().isOk());

            Producto afterReject = productoRepository.findById(producto.getId()).orElseThrow();
            assertEquals(1, afterReject.getStockActual());
            assertTrue(Boolean.TRUE.equals(afterReject.getDisponible()));
        } finally {
            Producto fresh = productoRepository.findById(producto.getId()).orElseThrow();
            fresh.setStockActual(originalStock);
            fresh.setDisponible(originalAvailable);
            fresh.setPrecioVenta(originalPrice);
            productoRepository.saveAndFlush(fresh);
        }
    }

    @Test
    @DisplayName("6. Remediación Mesas: PUT ignora cambio arbitrario de estado, valida estado en filtro, traslada y fusiona")
    void mesaAuditRemediationScenarios() throws Exception {
        mvc.perform(post("/api/v1/caja/abrir")
                        .header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fondoInicial\":100.00}"))
                .andExpect(status().isCreated());

        String suffix = UUID.randomUUID().toString().substring(0, 5);
        Mesa m1 = createFreeTestTable("AUD-M1-" + suffix);
        Mesa m2 = createFreeTestTable("AUD-M2-" + suffix);

        // Abrir m1 -> OCUPADA
        mvc.perform(post("/api/v1/mesas/" + m1.getId() + "/abrir")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("OCUPADA"));

        // PUT /mesas/{id} con estado="LIBRE" actualiza capacidad pero NO cambia el estado (A1)
        String updatePayload = """
                {
                  "numeroMesa": "%s",
                  "capacidad": 6,
                  "capacidadMaxima": 8,
                  "zoneName": "Salón Principal",
                  "reservable": true,
                  "estado": "LIBRE"
                }
                """.formatted(m1.getNumeroMesa());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/mesas/" + m1.getId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capacidad").value(6))
                .andExpect(jsonPath("$.estado").value("OCUPADA"));

        // Filtro con estado inválido -> 400 Bad Request (B3)
        mvc.perform(get("/api/v1/mesas/estado/INVALIDO")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        // Crear comanda en m1 y trasladarla a m2 (libre)
        var producto = productoRepository.findAll().stream()
                .filter(p -> Boolean.TRUE.equals(p.getDisponible()) && p.getStockActual() >= 5 && !p.isSoloInsumo())
                .findFirst().orElseThrow();
        String orderBody1 = """
                {
                  "mesaId": %d,
                  "numeroComensales": 2,
                  "items": [{"productoId": %d, "cantidad": 1}]
                }
                """.formatted(m1.getId(), producto.getId());
        mvc.perform(post("/api/v1/pedidos")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBody1))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/mesas/trasladar")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("origenId", String.valueOf(m1.getId()))
                        .param("destinoId", String.valueOf(m2.getId())))
                .andExpect(status().isOk());

        org.junit.jupiter.api.Assertions.assertEquals("LIBRE", mesaRepository.findById(m1.getId()).orElseThrow().getEstado());
        org.junit.jupiter.api.Assertions.assertEquals("OCUPADA", mesaRepository.findById(m2.getId()).orElseThrow().getEstado());

        // Abrir m1 de nuevo con otra comanda y fusionarla en m2
        mvc.perform(post("/api/v1/pedidos")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBody1))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/mesas/fusionar")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("origenId", String.valueOf(m1.getId()))
                        .param("destinoId", String.valueOf(m2.getId())))
                .andExpect(status().isOk());

        org.junit.jupiter.api.Assertions.assertEquals("LIBRE", mesaRepository.findById(m1.getId()).orElseThrow().getEstado());
        org.junit.jupiter.api.Assertions.assertEquals("OCUPADA", mesaRepository.findById(m2.getId()).orElseThrow().getEstado());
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
