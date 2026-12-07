package com.percy.cursos.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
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
import org.springframework.test.web.servlet.ResultActions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.UsuarioRepository;

/**
 * Pruebas de integración del módulo Multicaja (Fase 1):
 *  - Dos cajas con turnos abiertos al mismo tiempo, cobros y arqueo ciego individuales.
 *  - Bloqueo de doble turno en la misma caja y de doble turno del mismo cajero.
 *  - CRUD de cajas, Consolidado General y configuración de QRs Yape/Plin con almacenamiento seguro.
 *
 * Cada prueba cierra al terminar todos los turnos abiertos en la base PostgreSQL de pruebas.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MultiCashRegisterIntegrationTest {
    @org.springframework.beans.factory.annotation.Value("${app.seed.admin-pin:1111}")
    private String configuredAdminPin;

    private static final String SECOND_CASHIER = "cajero_multi_2";
    private static final String SECOND_CASHIER_PASSWORD = "cajaMulti123";

    // Firma PNG válida seguida de bytes de relleno: suficiente para la validación por magic bytes
    private static final byte[] PNG_BYTES = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52};

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    private String tokenAdmin;
    private String tokenCashier1;
    private String tokenCashier2;

    @BeforeEach
    void setUp() throws Exception {
        ensureSecondCashier();
        tokenAdmin = login("admin", "admin123");
        tokenCashier1 = login("cajero1", "caja123");
        tokenCashier2 = login(SECOND_CASHIER, SECOND_CASHIER_PASSWORD);
        closeAllOpenShifts();
    }

    @AfterEach
    void tearDown() throws Exception {
        closeAllOpenShifts();
    }

    // ---------------------------------------------------------------------------------------------
    // Multicaja
    // ---------------------------------------------------------------------------------------------

    @Test
    @DisplayName("MC-1. Dos cajas abiertas a la vez: cobros en el turno de cada operador, consolidado y arqueos individuales")
    void twoRegistersOpenSimultaneously() throws Exception {
        int caja01 = registerIdByCode("CAJA-01");
        int caja02 = registerIdByCode("CAJA-02");

        int shift1 = openShift(tokenCashier1, caja01, "100.00").andExpect(status().isCreated())
                .andExpect(jsonPath("$.cashRegister.code").value("CAJA-01"))
                .andExpect(jsonPath("$.estado").value("ABIERTO"))
                .andReturn().getResponse().getContentAsString().transform(this::idOf);
        int shift2 = openShift(tokenCashier2, caja02, "50.00").andExpect(status().isCreated())
                .andExpect(jsonPath("$.cashRegister.code").value("CAJA-02"))
                .andReturn().getResponse().getContentAsString().transform(this::idOf);

        // Ambas cajas figuran ocupadas por su cajero
        JsonNode registers = getJson("/api/v1/cash-registers", tokenCashier1);
        assertTrue(findByCode(registers, "CAJA-01").get("occupied").asBoolean());
        assertTrue(findByCode(registers, "CAJA-02").get("occupied").asBoolean());
        assertEquals(shift2, findByCode(registers, "CAJA-02").get("currentShiftId").asInt());

        // Cada cajero cobra en su propio turno y caja
        int product = createProduct("Multicaja Test " + System.nanoTime(), "15.00");
        String sale1 = chargeDirect(tokenCashier1, product, 2, "30.00", "EFECTIVO")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cashRegister.code").value("CAJA-01"))
                .andExpect(jsonPath("$.cashShiftId").value(shift1))
                // Arqueo ciego: la respuesta nunca incluye el turno con sus totales
                .andExpect(jsonPath("$.turnoCaja").doesNotExist())
                .andExpect(jsonPath("$.pagos[0].turnoCaja").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertNotNull(sale1);
        chargeDirect(tokenCashier2, product, 1, "15.00", "YAPE")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cashRegister.code").value("CAJA-02"))
                .andExpect(jsonPath("$.cashShiftId").value(shift2));

        // El cajero sigue sin ver los totales del sistema de su turno abierto
        mvc.perform(get("/api/v1/caja/turno-actual").header("Authorization", bearer(tokenCashier2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(shift2))
                .andExpect(jsonPath("$.totalEfectivoSistema").doesNotExist());

        // Consolidado (Admin): cada turno refleja solo sus cobros, con PLIN/YAPE separados
        JsonNode summary = getJson("/api/v1/cash-registers/consolidated-summary", tokenAdmin);
        assertTrue(summary.get("openRegisters").asInt() >= 2);
        JsonNode s1 = findShift(summary, "CAJA-01", shift1);
        JsonNode s2 = findShift(summary, "CAJA-02", shift2);
        assertMoney("30.00", s1.get("totalsByMethod").get("EFECTIVO"));
        assertMoney("0.00", s1.get("totalsByMethod").get("YAPE"));
        assertMoney("130.00", s1.get("expectedCash"));
        assertMoney("15.00", s2.get("totalsByMethod").get("YAPE"));
        assertMoney("0.00", s2.get("totalsByMethod").get("PLIN"));
        assertMoney("50.00", s2.get("expectedCash"));
        assertEquals("OPEN", findByCode(summary.get("registers"), "CAJA-01").get("status").asText());

        // Arqueo ciego individual: cerrar CAJA-01 no afecta al turno de CAJA-02
        closeOwnShift(tokenCashier1, "130.00").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(shift1))
                .andExpect(jsonPath("$.diferencia").value(0.00));
        mvc.perform(get("/api/v1/caja/hay-turno-abierto").header("Authorization", bearer(tokenCashier2)))
                .andExpect(jsonPath("$.abierto").value(true));
        closeOwnShift(tokenCashier2, "48.00").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(shift2))
                .andExpect(jsonPath("$.diferencia").value(-2.00));
    }

    @Test
    @DisplayName("MC-2. Bloqueos: una caja admite 1 turno abierto y un cajero solo 1 turno abierto")
    void doubleShiftIsBlocked() throws Exception {
        int caja02 = registerIdByCode("CAJA-02");
        int caja01 = registerIdByCode("CAJA-01");

        openShift(tokenCashier1, caja02, "20.00").andExpect(status().isCreated());

        // Otro cajero no puede abrir en la misma caja
        openShift(tokenCashier2, caja02, "20.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("ya tiene un turno abierto")));

        // El mismo cajero no puede abrir un segundo turno en otra caja
        openShift(tokenCashier1, caja01, "20.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("Ya tienes un turno abierto")));

        // Sin indicar caja, el segundo cajero recibe la primera caja física libre (no CAJA-02)
        openShiftWithoutRegister(tokenCashier2, "10.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cashRegister.code").value(Matchers.not("CAJA-02")))
                .andExpect(jsonPath("$.cashRegister.virtualChannel").value(false));
    }

    @Test
    @DisplayName("Dos solicitudes simultáneas del mismo cajero solo abren un turno físico")
    void concurrentRequestsCannotOpenTwoShiftsForOneCashier() throws Exception {
        int firstRegister = registerIdByCode("CAJA-01");
        int secondRegister = registerIdByCode("CAJA-02");
        CyclicBarrier start = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return openShift(tokenCashier1, firstRegister, "20.00").andReturn().getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return openShift(tokenCashier1, secondRegister, "20.00").andReturn().getResponse().getStatus();
            });
            int firstStatus = first.get(15, TimeUnit.SECONDS);
            int secondStatus = second.get(15, TimeUnit.SECONDS);
            assertEquals(201, Math.min(firstStatus, secondStatus));
            assertEquals(409, Math.max(firstStatus, secondStatus));
        }
    }

    @Test
    @DisplayName("Un turno operativo no puede abrirse manualmente en el canal virtual QR")
    void cannotManuallyOpenVirtualRegister() throws Exception {
        openShift(tokenCashier1, registerIdByCode("CAJA-DIGITAL"), "20.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("caja física")));

        openShift(tokenCashier1, registerIdByCode("CAJA-01"), "20.00").andExpect(status().isCreated());
    }

    @Test
    @DisplayName("MC-3. Sin turno propio no se puede cobrar ni cerrar; el cajero no puede cerrar turnos ajenos")
    void operatorWithoutShiftCannotCharge() throws Exception {
        int product = createProduct("Sin Turno Test " + System.nanoTime(), "10.00");
        chargeDirect(tokenCashier2, product, 1, "10.00", "EFECTIVO")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("No tienes un turno de caja abierto")));

        closeOwnShift(tokenCashier2, "0.00").andExpect(status().isNotFound());

        int shift1 = openShift(tokenCashier1, registerIdByCode("CAJA-01"), "0.00").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString().transform(this::idOf);
        mvc.perform(post("/api/v1/caja/cerrar").header("Authorization", bearer(tokenCashier2))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conteoEfectivoCiego\":0,\"forzarCierre\":true,\"shiftId\":" + shift1 + "}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("MC-4. CRUD de cajas: solo Admin, código único y cajas del sistema protegidas")
    void cashRegisterCrud() throws Exception {
        String code = "CAJA-T" + (System.nanoTime() % 100000);

        mvc.perform(post("/api/v1/cash-registers").header("Authorization", bearer(tokenCashier1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"name\":\"Caja Terraza\"}"))
                .andExpect(status().isForbidden());

        String created = mvc.perform(post("/api/v1/cash-registers").header("Authorization", bearer(tokenAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code.toLowerCase() + "\",\"name\":\"Caja Terraza\",\"location\":\"Terraza\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.occupied").value(false))
                .andReturn().getResponse().getContentAsString();
        int id = idOf(created);

        mvc.perform(post("/api/v1/cash-registers").header("Authorization", bearer(tokenAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"name\":\"Duplicada\"}"))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/cash-registers").header("Authorization", bearer(tokenAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"../x\",\"name\":\"Inválida\"}"))
                .andExpect(status().isBadRequest());

        // Desactivada: no admite apertura de turno
        mvc.perform(put("/api/v1/cash-registers/" + id).header("Authorization", bearer(tokenAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Caja Terraza\",\"location\":\"Terraza\",\"virtualChannel\":false,\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        openShift(tokenCashier1, id, "0.00").andExpect(status().isConflict());

        // Las cajas del sistema no se eliminan; una caja sin historial sí
        mvc.perform(delete("/api/v1/cash-registers/" + registerIdByCode("CAJA-DIGITAL")).header("Authorization", bearer(tokenAdmin)))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/v1/cash-registers/" + id).header("Authorization", bearer(tokenAdmin)))
                .andExpect(status().isNoContent());

        // Las cuatro cajas iniciales existen (siembra idempotente)
        JsonNode all = getJson("/api/v1/cash-registers?includeInactive=true", tokenAdmin);
        for (String c : new String[] {"CAJA-01", "CAJA-02", "CAJA-PUERTA", "CAJA-DIGITAL"}) {
            assertNotNull(findByCode(all, c), "Falta la caja sembrada " + c);
        }
        assertTrue(findByCode(all, "CAJA-DIGITAL").get("virtualChannel").asBoolean());

        // El consolidado es exclusivo del Administrador
        mvc.perform(get("/api/v1/cash-registers/consolidated-summary").header("Authorization", bearer(tokenCashier1)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/cash-registers/consolidated-summary?from=2026-02-10&to=2026-01-01")
                .header("Authorization", bearer(tokenAdmin)))
                .andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------------------------------------
    // QRs oficiales Yape/Plin y almacenamiento seguro
    // ---------------------------------------------------------------------------------------------

    @Test
    @DisplayName("MC-5. QRs Yape/Plin: validación de imagen por magic bytes, habilitación y lectura pública")
    void paymentMethodSettingsAndSecureStorage() throws Exception {
        // Un texto renombrado a .png se rechaza por su contenido real
        mvc.perform(multipart("/api/v1/payment-method-settings/YAPE/qr-image")
                .file(new MockMultipartFile("file", "qr.png", "image/png", "no soy una imagen".getBytes()))
                .header("Authorization", bearer(tokenAdmin)))
                .andExpect(status().isBadRequest());

        // Content-Type declarado distinto al real
        mvc.perform(multipart("/api/v1/payment-method-settings/YAPE/qr-image")
                .file(new MockMultipartFile("file", "qr.jpg", "image/jpeg", PNG_BYTES))
                .header("Authorization", bearer(tokenAdmin)))
                .andExpect(status().isBadRequest());

        // Solo Admin configura
        mvc.perform(multipart("/api/v1/payment-method-settings/YAPE/qr-image")
                .file(new MockMultipartFile("file", "qr.png", "image/png", PNG_BYTES))
                .header("Authorization", bearer(tokenCashier1)))
                .andExpect(status().isForbidden());

        // PLIN nunca recibe QR en las pruebas: no puede habilitarse aunque tenga titular y celular
        updatePaymentMethod("PLIN", null, null, false).andExpect(status().isOk());
        updatePaymentMethod("PLIN", "Jarana Bar SAC", "987654321", true)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("sube la imagen del QR")));

        // Celular inválido
        updatePaymentMethod("YAPE", "Jarana Bar", "12345", false).andExpect(status().isBadRequest());

        // Subida válida: el nombre guardado es un UUID generado por el servidor
        mvc.perform(multipart("/api/v1/payment-method-settings/YAPE/qr-image")
                .file(new MockMultipartFile("file", "../../etc/passwd.png", "image/png", PNG_BYTES))
                .header("Authorization", bearer(tokenAdmin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasQrImage").value(true))
                .andExpect(jsonPath("$.qrImageUrl").value(Matchers.startsWith("/api/v1/payment-method-settings/YAPE/qr-image")));

        updatePaymentMethod("YAPE", "  Jarana   Bar  ", "987 654 321", true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.holderName").value("Jarana Bar"))
                .andExpect(jsonPath("$.phoneNumber").value("987654321"))
                .andExpect(jsonPath("$.enabled").value(true));

        // Lectura pública sin token: lista de canales habilitados e imagen del QR
        String publicList = mvc.perform(get("/api/v1/public/payment-methods"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode yape = null;
        for (JsonNode n : mapper.readTree(publicList)) {
            if ("YAPE".equals(n.get("channel").asText())) yape = n;
        }
        assertNotNull(yape, "YAPE habilitado debe aparecer en la lista pública");
        mvc.perform(get(yape.get("qrImageUrl").asText()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(PNG_BYTES));

        // Canal inexistente → 404; capturas de pago exigen token; nombre manipulado → 404
        mvc.perform(get("/api/v1/public/payment-methods/BITCOIN/qr-image")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/files/payment-receipts/00000000-0000-0000-0000-000000000000.png"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/files/payment-receipts/..application.properties")
                .header("Authorization", bearer(tokenAdmin)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/files/payment-receipts/00000000-0000-0000-0000-000000000000.png")
                .header("Authorization", bearer(tokenCashier1)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("MC-6. Correlativos fiscales únicos en Multicaja (sin duplicados entre dos cajas)")
    void uniqueFiscalCorrelativesAcrossCashRegisters() throws Exception {
        int caja1 = registerIdByCode("CAJA-01");
        int caja2 = registerIdByCode("CAJA-02");
        openShift(tokenCashier1, caja1, "100.00").andExpect(status().isCreated());
        openShift(tokenCashier2, caja2, "100.00").andExpect(status().isCreated());

        JsonNode producto = getJson("/api/v1/productos/disponibles", tokenCashier1).get(0);
        int prodId = producto.get("id").asInt();
        BigDecimal price = producto.get("precioVenta").decimalValue();

        java.util.Set<String> emittedNumbers = new java.util.HashSet<>();
        for (int i = 0; i < 4; i++) {
            String token = (i % 2 == 0) ? tokenCashier1 : tokenCashier2;
            String body = "{\"tipoComprobante\":\"BOLETA\",\"referenciaCliente\":\"Multi-" + i + "\","
                    + "\"itemsDirectos\":[{\"productoId\":" + prodId + ",\"cantidad\":1}],"
                    + "\"pagos\":[{\"metodoPago\":\"EFECTIVO\",\"montoPagado\":" + price + ",\"montoRecibido\":" + price + "}]}";
            String res = mvc.perform(post("/api/v1/ventas/cobrar")
                            .header("Authorization", bearer(token))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            String comprobante = mapper.readTree(res).get("comprobante").asText();
            assertTrue(emittedNumbers.add(comprobante), "Correlativo duplicado detectado: " + comprobante);
        }
        assertEquals(4, emittedNumbers.size());
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private void ensureSecondCashier() {
        if (!usuarioRepository.existsByUsername(SECOND_CASHIER)) {
            usuarioRepository.save(new Usuario("Beto Cajero Multicaja", SECOND_CASHIER,
                    passwordEncoder.encode(SECOND_CASHIER_PASSWORD), null, "ROLE_CAJERO"));
        }
    }

    private String login(String user, String pass) throws Exception {
        String res = mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + user + "\",\"password\":\"" + pass + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(res).get("token").asText();
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private int idOf(String json) {
        try {
            return mapper.readTree(json).get("id").asInt();
        } catch (Exception ex) {
            throw new AssertionError("Respuesta sin id: " + json, ex);
        }
    }

    private JsonNode getJson(String url, String token) throws Exception {
        String res = mvc.perform(get(url).header("Authorization", bearer(token)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(res);
    }

    private JsonNode findByCode(JsonNode array, String code) {
        for (JsonNode n : array) {
            if (code.equals(n.get("code").asText())) return n;
        }
        return null;
    }

    @Test
    void rejectsOpeningOutsideToleranceWithoutAuthorization() throws Exception {
        int register = createOpeningTestRegister();
        mvc.perform(put("/api/v1/cash-registers/" + register)
                .header("Authorization", bearer(tokenAdmin)).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Caja de prueba","virtualChannel":false,"active":true,
                         "suggestedOpeningFloat":100,"openingTolerance":5}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestedOpeningFloat").value(100));
        submitOpening(register, """
                {"fondoInicial":90,"denominations":{"50":1,"20":2},"openingNote":"Cambio de sencillo"}
                """).andExpect(status().isConflict());

        // Una diferencia exactamente igual a la tolerancia no requiere autorización.
        submitOpening(register, """
                {"fondoInicial":95,"denominations":{"50":1,"20":2,"5":1}}
                """).andExpect(status().isCreated());
        closeOwnShift(tokenCashier1, "95.00").andExpect(status().isOk());

        Usuario admin = usuarioRepository.findByUsername("admin").orElseThrow();
        var authorized = mapper.createObjectNode();
        authorized.put("fondoInicial", 90);
        authorized.putObject("denominations").put("50", 1).put("20", 2);
        authorized.put("openingNote", "Cambio de sencillo");
        authorized.put("adminPin", configuredAdminPin);
        submitOpening(register, mapper.writeValueAsString(authorized)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.adminPin").doesNotExist());
        closeOwnShift(tokenCashier1, "90.00").andExpect(status().isOk())
                .andExpect(jsonPath("$.openingAuthorizedBy.id").value(admin.getId()))
                .andExpect(jsonPath("$.openingAuthorizedBy.pin").doesNotExist());
    }

    @Test
    void rejectsInconsistentDenominations() throws Exception {
        int register = createOpeningTestRegister();
        submitOpening(register, """
                {"fondoInicial":10,"denominations":{"0.50":4}}
                """).andExpect(status().isBadRequest());
        submitOpening(register, """
                {"fondoInicial":1,"denominations":{"0.50":1.5}}
                """).andExpect(status().isBadRequest());
        submitOpening(register, """
                {"fondoInicial":2,"denominations":{"0.50":4}}
                """).andExpect(status().isCreated());
    }

    @Test
    void recordsContinuityFromLastClosedShiftAndRestrictsAudit() throws Exception {
        int register = createOpeningTestRegister();
        int previous = openShift(tokenCashier1, register, "20.00").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString().transform(this::idOf);
        closeOwnShift(tokenCashier1, "25.00").andExpect(status().isOk());

        mvc.perform(get("/api/v1/caja/opening-checklist")
                .param("cashRegisterId", Integer.toString(register))
                .header("Authorization", bearer(tokenCashier1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.previousShift.id").value(previous))
                .andExpect(jsonPath("$.previousShift.countedCash").value(25))
                .andExpect(jsonPath("$.openingTolerance").value(5));

        int shift = submitOpening(register, """
                {"fondoInicial":22,"denominations":{"20":1,"2":1}}
                """).andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalEfectivoSistema").doesNotExist())
                .andReturn().getResponse().getContentAsString().transform(this::idOf);
        closeOwnShift(tokenCashier1, "22.00").andExpect(status().isOk())
                .andExpect(jsonPath("$.previousShiftId").value(previous))
                .andExpect(jsonPath("$.openingExpectedFloat").value(25))
                .andExpect(jsonPath("$.openingDifference").value(-3))
                .andExpect(jsonPath("$.openingDenominations").isString())
                .andExpect(jsonPath("$.handoverFromUser.username").value("cajero1"));

        mvc.perform(get("/api/v1/cash-audit-events").header("Authorization", bearer(tokenCashier1)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/cash-audit-events").header("Authorization", bearer(tokenAdmin))
                .param("eventType", "OPENING_DIFFERENCE").param("cashRegisterId", Integer.toString(register)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].shiftId").value(shift))
                .andExpect(jsonPath("$.items[0].amount").value(-3));
    }

    private int createOpeningTestRegister() throws Exception {
        return mvc.perform(post("/api/v1/cash-registers").header("Authorization", bearer(tokenAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"AP-%s","name":"Caja de prueba","virtualChannel":false}
                        """.formatted(Long.toString(System.nanoTime(), 36))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString().transform(this::idOf);
    }

    private ResultActions submitOpening(int register, String body) throws Exception {
        var payload = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(body);
        payload.put("cashRegisterId", register);
        return mvc.perform(post("/api/v1/caja/abrir").header("Authorization", bearer(tokenCashier1))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(payload)));
    }

    private JsonNode findShift(JsonNode summary, String registerCode, int shiftId) {
        JsonNode register = findByCode(summary.get("registers"), registerCode);
        assertNotNull(register, "El consolidado no incluye " + registerCode);
        for (JsonNode s : register.get("shifts")) {
            if (s.get("shiftId").asInt() == shiftId) return s;
        }
        throw new AssertionError("El consolidado no incluye el turno " + shiftId + " en " + registerCode);
    }

    private static void assertMoney(String expected, JsonNode actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual.decimalValue()),
                "Monto esperado " + expected + " pero fue " + actual);
    }

    private int registerIdByCode(String code) throws Exception {
        JsonNode node = findByCode(getJson("/api/v1/cash-registers?includeInactive=true", tokenAdmin), code);
        assertNotNull(node, "No existe la caja " + code);
        return node.get("id").asInt();
    }

    private ResultActions openShift(String token, int registerId, String openingFloat) throws Exception {
        return mvc.perform(post("/api/v1/caja/abrir").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fondoInicial\":" + openingFloat + ",\"cashRegisterId\":" + registerId + "}"));
    }

    private ResultActions openShiftWithoutRegister(String token, String openingFloat) throws Exception {
        return mvc.perform(post("/api/v1/caja/abrir").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fondoInicial\":" + openingFloat + "}"));
    }

    private ResultActions closeOwnShift(String token, String countedCash) throws Exception {
        return mvc.perform(post("/api/v1/caja/cerrar").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conteoEfectivoCiego\":" + countedCash + ",\"forzarCierre\":true}"));
    }

    // Deja la BD sin turnos abiertos (el Admin puede cerrar el turno de cualquier cajero)
    private void closeAllOpenShifts() throws Exception {
        for (JsonNode r : getJson("/api/v1/cash-registers?includeInactive=true", tokenAdmin)) {
            if (r.get("occupied").asBoolean()) {
                mvc.perform(post("/api/v1/caja/cerrar").header("Authorization", bearer(tokenAdmin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"conteoEfectivoCiego\":0,\"forzarCierre\":true,\"shiftId\":" + r.get("currentShiftId").asInt() + "}"))
                        .andExpect(status().isOk());
            }
        }
        assertFalse(getJson("/api/v1/caja/hay-turno-abierto", tokenAdmin).get("anyShiftOpen").asBoolean());
    }

    private int createProduct(String name, String price) throws Exception {
        int categoryId = -1;
        String cats = mvc.perform(get("/api/v1/categorias")).andReturn().getResponse().getContentAsString();
        for (JsonNode c : mapper.readTree(cats)) {
            if ("BARRA".equals(c.path("estacion").asText())) {
                categoryId = c.get("id").asInt();
                break;
            }
        }
        String res = mvc.perform(post("/api/v1/productos").header("Authorization", bearer(tokenAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"categoriaId\":" + categoryId + ",\"nombre\":\"" + name + "\",\"precioVenta\":" + price
                        + ",\"costoReferencial\":5.00,\"stockActual\":20,\"stockMinimo\":2}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return idOf(res);
    }

    private ResultActions chargeDirect(String token, int productId, int qty, String total, String method) throws Exception {
        return mvc.perform(post("/api/v1/ventas/cobrar").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipoComprobante\":\"TICKET_VENTA\",\"itemsDirectos\":[{\"productoId\":" + productId
                        + ",\"cantidad\":" + qty + "}],\"pagos\":[{\"metodoPago\":\"" + method + "\",\"montoPagado\":" + total + "}]}"));
    }

    private ResultActions updatePaymentMethod(String channel, String holder, String phone, boolean enabled) throws Exception {
        String body = "{\"holderName\":" + (holder == null ? "null" : "\"" + holder + "\"")
                + ",\"phoneNumber\":" + (phone == null ? "null" : "\"" + phone + "\"")
                + ",\"enabled\":" + enabled + "}";
        return mvc.perform(put("/api/v1/payment-method-settings/" + channel).header("Authorization", bearer(tokenAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }
}
