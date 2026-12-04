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
import com.percy.cursos.repository.MesaRepository;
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
    @DisplayName("2. Kiosco QR: pago en efectivo por mozo y liquidación final en caja física")
    void cashOrderCollectedByWaiterAndSettledInCashierShift() throws Exception {
        Mesa mesa = createFreeTestTable("QR-T2-" + UUID.randomUUID().toString().substring(0, 6));
        Producto producto = productoRepository.findByDisponibleTrue().stream()
                .filter(p -> p.getStockActual() != null && p.getStockActual() >= 5)
                .findFirst()
                .orElseThrow();

        // Pedido CASH desde QR
        String cashOrderJson = "{\"items\":[{\"productId\":" + producto.getId() + ",\"quantity\":1}],"
                + "\"paymentMode\":\"CASH\",\"cashReceived\":50.00}";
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

        // Mozo confirma cobro en mesa -> pasa a COLLECTED_BY_WAITER y entra al KDS
        mvc.perform(post("/api/v1/qr-orders/" + qrPaymentId + "/collect-cash")
                        .header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("COLLECTED_BY_WAITER"))
                .andExpect(jsonPath("$.orderStatus").value("PENDIENTE"));

        mvc.perform(post("/api/v1/qr-orders/" + qrPaymentId + "/settle-cash")
                        .header("Authorization", "Bearer " + cashierToken))
                .andExpect(status().isConflict());

        String openedShift = mvc.perform(post("/api/v1/caja/abrir")
                        .header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fondoInicial\":100.00}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int shiftId = mapper.readTree(openedShift).get("id").asInt();

        // Cajero liquida el efectivo del mozo en su turno físico
        mvc.perform(post("/api/v1/qr-orders/" + qrPaymentId + "/settle-cash")
                        .header("Authorization", "Bearer " + cashierToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("VERIFIED_AND_SETTLED"))
                .andExpect(jsonPath("$.orderStatus").value("PAGADO"));

        // Verificar como ADMIN que el turno de caja acumuló el monto en efectivo (arqueo ciego oculta al cajero)
        mvc.perform(get("/api/v1/caja/turno-actual")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEfectivoSistema").value(producto.getPrecioVenta().doubleValue()));

        mvc.perform(post("/api/v1/table-sessions/" + sessionId + "/close")
                        .header("Authorization", "Bearer " + waiter1Token))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/caja/cerrar")
                        .header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shiftId\":" + shiftId + ",\"forzarCierre\":true,\"conteoEfectivoCiego\":"
                                + producto.getPrecioVenta().add(BigDecimal.valueOf(100)) + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(shiftId))
                .andExpect(jsonPath("$.estado").value("CERRADO"))
                .andExpect(jsonPath("$.diferencia").value(0));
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
