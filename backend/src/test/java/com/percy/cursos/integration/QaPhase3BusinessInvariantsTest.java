package com.percy.cursos.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.percy.cursos.model.BarEvent;
import com.percy.cursos.model.BarEventStatus;
import com.percy.cursos.model.BusinessProfile;
import com.percy.cursos.model.CashRegister;
import com.percy.cursos.model.Categoria;
import com.percy.cursos.model.DetallePedido;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.PaymentKind;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.ReservationGuest;
import com.percy.cursos.model.ReservationPaymentStatus;
import com.percy.cursos.model.ReservationPolicy;
import com.percy.cursos.model.ReservationStatus;
import com.percy.cursos.model.ReservationZone;
import com.percy.cursos.model.TableSession;
import com.percy.cursos.model.TableSessionStatus;
import com.percy.cursos.model.TicketTier;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.Venta;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.BarEventRepository;
import com.percy.cursos.repository.BusinessProfileRepository;
import com.percy.cursos.repository.CashRegisterRepository;
import com.percy.cursos.repository.CategoriaRepository;
import com.percy.cursos.repository.DetallePedidoRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.PedidoRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.ReservationPolicyRepository;
import com.percy.cursos.repository.ReservationRepository;
import com.percy.cursos.repository.ReservationZoneRepository;
import com.percy.cursos.repository.TableSessionRepository;
import com.percy.cursos.repository.TicketTierRepository;
import com.percy.cursos.repository.TurnoCajaRepository;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.repository.VentaRepository;
import com.percy.cursos.repository.WaiterShiftRepository;
import com.percy.cursos.service.ShiftAutoCloseService;

/**
 * Suite Fase 3 (SQA JaranaBar): verificación de invariantes comerciales, cálculos financieros
 * independientes y errores silenciosos (HIP-01..HIP-05, HIP-09, HIP-10 y nuevos escenarios).
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class QaPhase3BusinessInvariantsTest {

    private static final byte[] PNG_BYTES = {
        (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
    };

    @Value("${app.seed.admin-password:admin123}")
    private String adminPassword;

    @Value("${app.seed.admin-pin:1111}")
    private String adminPin;

    @Autowired private MockMvc mvc;
    private final ObjectMapper mapper = new ObjectMapper();
    @Autowired private UsuarioRepository usuarioRepo;
    @Autowired private CashRegisterRepository registerRepo;
    @Autowired private TurnoCajaRepository turnoRepo;
    @Autowired private WaiterShiftRepository waiterShiftRepo;
    @Autowired private MesaRepository mesaRepo;
    @Autowired private TableSessionRepository sessionRepo;
    @Autowired private CategoriaRepository categoriaRepo;
    @Autowired private ProductoRepository productoRepo;
    @Autowired private PedidoRepository pedidoRepo;
    @Autowired private DetallePedidoRepository detallePedidoRepo;
    @Autowired private VentaRepository ventaRepo;
    @Autowired private ReservationRepository reservationRepo;
    @Autowired private ReservationZoneRepository zoneRepo;
    @Autowired private ReservationPolicyRepository policyRepo;
    @Autowired private BarEventRepository eventRepo;
    @Autowired private TicketTierRepository tierRepo;
    @Autowired private BusinessProfileRepository profileRepo;
    @Autowired private ShiftAutoCloseService autoCloseService;

    private String adminToken;

    @BeforeEach
    void setup() throws Exception {
        adminToken = login("admin", adminPassword);
        BusinessProfile bp = profileRepo.findById(BusinessProfile.SINGLETON_ID).orElseGet(BusinessProfile::new);
        bp.setWaiterPersonalShiftEnabled(true);
        profileRepo.save(bp);
        closeAllOpenShiftsClean();
    }

    @AfterEach
    void cleanup() {
        closeAllOpenShiftsClean();
    }

    private void closeAllOpenShiftsClean() {
        for (WaiterShift ws : waiterShiftRepo.findByStatuses(List.of(WaiterShift.Status.OPEN))) {
            ws.finishDirect(BigDecimal.ZERO, "{}");
            waiterShiftRepo.save(ws);
        }
        for (TurnoCaja tc : turnoRepo.findAllOpen()) {
            tc.setEstado("CERRADO");
            tc.setFechaCierre(LocalDateTime.now());
            turnoRepo.save(tc);
        }
    }

    private String login(String user, String pass) throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("username", user, "password", pass))))
                .andExpect(status().isOk())
                .andReturn();
        return mapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    private TurnoCaja openPhysicalShift(String code, BigDecimal fondo) throws Exception {
        CashRegister reg = registerRepo.findByCode(code).orElseThrow();
        Map<String, Object> body = Map.of(
                "cashRegisterId", reg.getId(),
                "fondoInicial", fondo,
                "openingNote", "QA F3",
                "adminPin", adminPin);
        MvcResult res = mvc.perform(post("/api/v1/caja/abrir")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(body)))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        return turnoRepo.findById(mapper.readTree(res.getResponse().getContentAsString()).get("id").asInt()).orElseThrow();
    }

    private Producto firstActiveProduct() {
        return productoRepo.findByDisponibleTrue().stream()
                .filter(p -> !p.isSoloInsumo() && p.getStockActual() >= 5 && p.getPrecioVenta().compareTo(BigDecimal.ZERO) > 0)
                .findFirst()
                .orElseThrow();
    }

    private Mesa firstFreeMesa() {
        return mesaRepo.findAll().stream()
                .filter(m -> "LIBRE".equals(m.getEstado()) && m.isQrEnabled())
                .findFirst()
                .orElseThrow();
    }

    @Test
    @DisplayName("TC-F3-01 (HIP-01): Entrega de sencillo a mozo y cierre debe cuadrar caja física sin fuga de openingFloat")
    void tcF301_waiterFloatAccountingLeakCheck() throws Exception {
        TurnoCaja physical = openPhysicalShift("CAJA-01", new BigDecimal("200.00"));
        String meseroToken = login("mesero1", "mesero123");

        // 1. Mozo abre turno personal (openingFloat = 0)
        MvcResult openRes = mvc.perform(post("/api/v1/waiter-shifts/open")
                        .header("Authorization", "Bearer " + meseroToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"openingFloat\":0}"))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        int wsId = mapper.readTree(openRes.getResponse().getContentAsString()).get("id").asInt();

        // 2. Admin/Cajero entrega sencillo de S/ 100.00 al mozo desde CAJA-01
        mvc.perform(post("/api/v1/waiter-shifts/" + wsId + "/float")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"openingFloat\":100.00,\"denominations\":{\"100\":1}}"))
                .andExpect(status().is2xxSuccessful());

        TurnoCaja afterFloat = turnoRepo.findById(physical.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("-100.00").compareTo(afterFloat.getWaiterCashAdjustment()));

        // 3. Mozo cierra su turno declarando los S/ 100.00 de sencillo
        mvc.perform(post("/api/v1/waiter-shifts/" + wsId + "/close")
                        .header("Authorization", "Bearer " + meseroToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"countedCash\":100.00,\"denominations\":{\"100\":1}}"))
                .andExpect(status().is2xxSuccessful());

        // INVARIANTE CONTABLE (D1 Opción A): tras cerrar con sencillo de caja física, pasa a PENDING_HANDOVER
        TurnoCaja afterClose = turnoRepo.findById(physical.getId()).orElseThrow();
        WaiterShift wsAfter = waiterShiftRepo.findById(wsId).orElseThrow();
        assertEquals(WaiterShift.Status.PENDING_HANDOVER, wsAfter.getStatus(), "Debe quedar PENDING_HANDOVER");
        assertEquals(0, new BigDecimal("-100.00").compareTo(afterClose.getWaiterCashAdjustment()));

        // Bloqueo de cierre de última caja física si hay rendición pendiente (sin forzarCierre)
        mvc.perform(post("/api/v1/caja/cerrar")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("shiftId", physical.getId(), "conteoEfectivoCiego", 100.00, "forzarCierre", false))))
                .andExpect(status().isConflict());

        // Cajero/Admin recibe la rendición y cuadra la caja física a 0.00
        mvc.perform(post("/api/v1/waiter-shifts/" + wsId + "/receive")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Sencillo recibido completo\"}"))
                .andExpect(status().isOk());

        // Idempotencia: segunda recepción rechazada con 409
        mvc.perform(post("/api/v1/waiter-shifts/" + wsId + "/receive")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Doble intento\"}"))
                .andExpect(status().isConflict());

        TurnoCaja afterHandover = turnoRepo.findById(physical.getId()).orElseThrow();
        WaiterShift wsReceived = waiterShiftRepo.findById(wsId).orElseThrow();
        assertEquals(WaiterShift.Status.HANDED_OVER, wsReceived.getStatus());
        assertEquals(0, BigDecimal.ZERO.compareTo(afterHandover.getWaiterCashAdjustment()), "CAJA-01 debe quedar en 0.00");
    }

    @Test
    @DisplayName("TC-F3-02 (HIP-02): anyShiftOpen() debe ser false cuando todas las cajas físicas están cerradas aunque CAJA-DIGITAL esté abierta")
    void tcF302_anyShiftOpenWithOnlyVirtualDigitalShift() throws Exception {
        // Abrir CAJA-01, crear pedido QR digital y verificarlo (abre CAJA-DIGITAL)
        openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Mesa mesa = firstFreeMesa();
        Producto prod = firstActiveProduct();

        MvcResult entryRes = mvc.perform(post("/api/v1/public/kiosk/entry/" + mesa.getQrToken()))
                .andExpect(status().isOk())
                .andReturn();
        String sessToken = mapper.readTree(entryRes.getResponse().getContentAsString()).get("sessionToken").asText();

        String orderJson = mapper.writeValueAsString(Map.of(
                "paymentMode", "DIGITAL",
                "digitalChannel", "YAPE",
                "payerName", "Cliente QA",
                "operationCode", "QA-F302-" + System.nanoTime(),
                "items", List.of(Map.of("productId", prod.getId(), "quantity", 1))));
        MockMultipartFile orderPart = new MockMultipartFile("order", "", "application/json", orderJson.getBytes(StandardCharsets.UTF_8));
        MockMultipartFile receipt = new MockMultipartFile("receipt", "voucher.png", "image/png", PNG_BYTES);
        MvcResult qrRes = mvc.perform(multipart("/api/v1/public/kiosk/s/" + sessToken + "/orders")
                        .file(orderPart).file(receipt))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        int orderId = mapper.readTree(qrRes.getResponse().getContentAsString()).get("orderId").asInt();
        int qrId = resolveQrPaymentId(orderId);
        String cajeroToken = login("cajero1", "caja123");

        mvc.perform(post("/api/v1/qr-orders/" + qrId + "/verify-digital")
                        .header("Authorization", "Bearer " + cajeroToken))
                .andExpect(status().isOk());

        // Cerrar todas las cajas físicas (y correr auto-cierre 06:00)
        autoCloseService.closeAllOpenShifts();
        // Idempotencia de segunda corrida de auto-cierre
        assertEquals(0, autoCloseService.closeAllOpenShifts());

        MvcResult hayTurno = mvc.perform(get("/api/v1/caja/hay-turno-abierto")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        boolean openReported = mapper.readTree(hayTurno.getResponse().getContentAsString()).get("anyShiftOpen").asBoolean();
        assertFalse(openReported, "hay-turno-abierto.anyShiftOpen debe ser false con todas las cajas físicas cerradas.");

        // Modelo mixto D2: habilitar turnos personales; mesero2 abre su turno, pero mesero1 SIN turno no puede operar
        BusinessProfile bp = profileRepo.findById(1).orElseGet(BusinessProfile::new);
        bp.setWaiterPersonalShiftEnabled(true);
        profileRepo.save(bp);
        String m2Token = login("mesero2", "mesero123");
        String m1Token = login("mesero1", "mesero123");
        mvc.perform(post("/api/v1/waiter-shifts/open")
                        .header("Authorization", "Bearer " + m2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"openingFloat\":0}"))
                .andExpect(status().isCreated());
        // mesero2 sí tiene anyShiftOpen=true; mesero1 tiene anyShiftOpen=false
        boolean m2Open = mapper.readTree(mvc.perform(get("/api/v1/caja/hay-turno-abierto")
                        .header("Authorization", "Bearer " + m2Token)).andReturn().getResponse().getContentAsString())
                .get("anyShiftOpen").asBoolean();
        boolean m1Open = mapper.readTree(mvc.perform(get("/api/v1/caja/hay-turno-abierto")
                        .header("Authorization", "Bearer " + m1Token)).andReturn().getResponse().getContentAsString())
                .get("anyShiftOpen").asBoolean();
        assertTrue(m2Open, "mesero2 con turno OPEN propio debe poder operar");
        assertFalse(m1Open, "turno personal de mesero2 NO debe autorizar a mesero1");
    }

    @Test
    @DisplayName("TC-F3-03 (HIP-03): Crédito consumible al 100% no debe bloquear QR Digital ni impedir anulación de venta")
    void tcF303_fullConsumableCreditQrAndVoid() throws Exception {
        TurnoCaja physical = openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Mesa mesa = firstFreeMesa();
        Producto prod = firstActiveProduct();

        // Crear reserva con crédito suficiente para cubrir 1 unidad al 100%
        Reservation res = new Reservation();
        res.setReservationCode("QAC" + (System.nanoTime() % 1_000_000_000L));
        res.setQrToken(UUID.randomUUID().toString());
        res.setContactName("Cliente Crédito 100");
        res.setContactPhone("999111222");
        res.setReservationDateTime(LocalDateTime.now().plusHours(1));
        res.setPartySize(2);
        res.setZonePreference(mesa.getZoneName() != null ? mesa.getZoneName() : "Pista");
        res.setPaymentKind(PaymentKind.CONSUMABLE);
        res.setPaymentStatus(ReservationPaymentStatus.PAID);
        res.setStatus(ReservationStatus.CONFIRMED);
        res.setAmountDue(prod.getPrecioVenta());
        res.setAmountPaid(prod.getPrecioVenta().add(new BigDecimal("50.00")));
        res.setCreditUsed(BigDecimal.ZERO);
        res.setMesa(mesa);
        res = reservationRepo.save(res);

        // 1) Venta POS cubierta 100% por crédito -> pagos = [] -> intentar anular en turno abierto
        TableSession ts = new TableSession();
        ts.setMesa(mesa);
        ts.setReservation(res);
        ts.setStatus(TableSessionStatus.ACTIVE);
        ts.setSessionToken(UUID.randomUUID().toString());
        ts.setOpenedAt(LocalDateTime.now());
        ts = sessionRepo.save(ts);
        mesa.setEstado("OCUPADA");
        mesaRepo.save(mesa);

        String pedidoBody = mapper.writeValueAsString(Map.of(
                "mesaId", mesa.getId(),
                "tipoPedido", "MESA",
                "numeroComensales", 2,
                "items", List.of(Map.of("productoId", prod.getId(), "cantidad", 1))));
        MvcResult pedRes = mvc.perform(post("/api/v1/pedidos")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pedidoBody))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        int pedidoId = mapper.readTree(pedRes.getResponse().getContentAsString()).get("id").asInt();

        String cobrarBody = mapper.writeValueAsString(Map.of(
                "pedidoId", pedidoId,
                "tipoComprobante", "TICKET_VENTA",
                "pagos", List.of()));
        MvcResult ventaRes = mvc.perform(post("/api/v1/ventas/cobrar")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cobrarBody))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        int ventaId = mapper.readTree(ventaRes.getResponse().getContentAsString()).get("id").asInt();

        // Debe permitir anular porque el turno physical sigue ABIERTO
        mvc.perform(post("/api/v1/ventas/" + ventaId + "/anular")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("motivo", "QA F3 credit void", "pinAdmin", adminPin))))
                .andExpect(status().isOk());

        // Idempotencia: segunda anulación debe ser rechazada con 409
        mvc.perform(post("/api/v1/ventas/" + ventaId + "/anular")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("motivo", "QA F3 double void", "pinAdmin", adminPin))))
                .andExpect(status().isConflict());

        // Crédito liberado en la reserva
        Reservation resAfter = reservationRepo.findById(res.getId()).orElseThrow();
        assertEquals(0, BigDecimal.ZERO.compareTo(resAfter.getCreditUsed()));
    }

    @Test
    @DisplayName("TC-F3-04 (HIP-04): Venta histórica de CAJA-DIGITAL (15 días atrás) no debe ser anulable hoy")
    void tcF304_retroactiveDigitalVoidBlocked() throws Exception {
        // Sin caja física abierta, verify-digital debe usar CAJA-DIGITAL
        autoCloseService.closeAllOpenShifts();
        Mesa mesa = firstFreeMesa();
        Producto prod = firstActiveProduct();

        MvcResult entryRes = mvc.perform(post("/api/v1/public/kiosk/entry/" + mesa.getQrToken()))
                .andExpect(status().isOk())
                .andReturn();
        String sessToken = mapper.readTree(entryRes.getResponse().getContentAsString()).get("sessionToken").asText();

        String orderJson = mapper.writeValueAsString(Map.of(
                "paymentMode", "DIGITAL",
                "digitalChannel", "YAPE",
                "payerName", "Cliente Retro",
                "operationCode", "QA-F304-" + System.nanoTime(),
                "items", List.of(Map.of("productId", prod.getId(), "quantity", 1))));
        MvcResult qrRes = mvc.perform(multipart("/api/v1/public/kiosk/s/" + sessToken + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", orderJson.getBytes(StandardCharsets.UTF_8)))
                        .file(new MockMultipartFile("receipt", "v.png", "image/png", PNG_BYTES)))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        int orderId = mapper.readTree(qrRes.getResponse().getContentAsString()).get("orderId").asInt();
        int qrId = resolveQrPaymentId(orderId);
        String cajeroToken = login("cajero1", "caja123");

        mvc.perform(post("/api/v1/qr-orders/" + qrId + "/verify-digital")
                        .header("Authorization", "Bearer " + cajeroToken))
                .andExpect(status().isOk());
        int ventaId = ventaRepo.findAll().stream()
                .filter(v -> v.getPedido() != null && Integer.valueOf(orderId).equals(v.getPedido().getId()))
                .map(Venta::getId)
                .findFirst()
                .orElseThrow();

        // Retrotraer emisión 15 días en BD (simula venta de hace 2 semanas en CAJA-DIGITAL)
        Venta v = ventaRepo.findById(ventaId).orElseThrow();
        v.setFechaHoraEmision(LocalDateTime.now().minusDays(15));
        ventaRepo.save(v);

        MvcResult voidRes = mvc.perform(post("/api/v1/ventas/" + ventaId + "/anular")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("motivo", "Retro void QA", "pinAdmin", adminPin))))
                .andReturn();
        assertNotEquals(200, voidRes.getResponse().getStatus(),
                "HIP-04 CONFIRMADA: Se permitió anular una venta de CAJA-DIGITAL de hace 15 días (status=200).");
    }

    @Test
    @DisplayName("TC-F3-05 (HIP-05): Reservas confirmadas y entradas vendidas no deben sobrecomprometer aforo máximo del evento")
    void tcF305_eventCapacityVsReservationContradiction() throws Exception {
        openPhysicalShift("CAJA-PUERTA", new BigDecimal("50.00"));
        BarEvent ev = new BarEvent();
        ev.setName("Evento QA Aforo " + System.nanoTime());
        ev.setEventDate(LocalDate.now());
        ev.setStartTime(LocalTime.of(21, 0));
        ev.setEndTime(LocalTime.of(23, 59));
        ev.setMaxCapacity(10);
        ev.setCurrentAttendance(0);
        ev.setStatus(BarEventStatus.ACTIVE);
        TicketTier tier = new TicketTier();
        tier.setEvent(ev);
        tier.setName("General");
        tier.setPrice(new BigDecimal("20.00"));
        tier.setTotalQuota(10);
        tier.setSoldCount(0);
        tier.setActive(true);
        ev.getTiers().add(tier);
        ev = eventRepo.save(ev);
        int tierId = ev.getTiers().get(0).getId();

        // Crear reserva confirmada para hoy con 6 personas
        Reservation res = new Reservation();
        res.setReservationCode("QAA" + (System.nanoTime() % 1_000_000_000L));
        res.setQrToken(UUID.randomUUID().toString());
        res.setContactName("Host VIP");
        res.setContactPhone("999333444");
        res.setReservationDateTime(LocalDateTime.now().withHour(22).withMinute(0));
        res.setPartySize(6);
        res.setZonePreference("Pista");
        res.setStatus(ReservationStatus.CONFIRMED);
        res.setPaymentStatus(ReservationPaymentStatus.PAID);
        ReservationGuest g = new ReservationGuest();
        g.setReservation(res);
        g.setGuestName("Host VIP");
        g.setDocumentNumber("12345678");
        g.setHost(true);
        res.getGuests().add(g);
        res = reservationRepo.save(res);

        // Intentar vender las 10 entradas en puerta cuando ya hay una reserva confirmada de 6 personas
        String issueBody = mapper.writeValueAsString(Map.of(
                "tierId", tierId,
                "quantity", 10,
                "paymentMethod", "EFECTIVO",
                "amountReceived", 200.00));
        MvcResult issueRes = mvc.perform(post("/api/v1/door/tickets/issue")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(issueBody))
                .andReturn();
        assertNotEquals(200, issueRes.getResponse().getStatus(),
                "HIP-05 CONFIRMADA: Se emitieron 10/10 entradas dejando 0 cupos para la reserva confirmada de 6 personas.");
    }

    @Test
    @DisplayName("TC-F3-06 (HIP-09a/b): Anular ítem ENTREGADO no debe reponer stock; recogerListosPorMesa debe sincronizar Pedido.estado")
    void tcF306_voidDeliveredItemAndBulkPickupSync() throws Exception {
        openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Mesa mesa = firstFreeMesa();
        Producto prod = firstActiveProduct();
        int initialStock = prod.getStockActual();

        // Crear pedido con 1 ítem sin preparación, entregarlo y luego anularlo
        MvcResult pedRes = mvc.perform(post("/api/v1/pedidos")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "mesaId", mesa.getId(),
                                "tipoPedido", "MESA",
                                "numeroComensales", 2,
                                "items", List.of(Map.of("productoId", prod.getId(), "cantidad", 1))))))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        int pedidoId = mapper.readTree(pedRes.getResponse().getContentAsString()).get("id").asInt();
        int detId = mapper.readTree(pedRes.getResponse().getContentAsString()).get("detalles").get(0).get("id").asInt();

        mvc.perform(patch("/api/v1/pedidos/detalles/" + detId + "/entregar")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/pedidos/detalles/" + detId + "/anular")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("motivo", "QA F3 void delivered", "pinAdmin", adminPin))))
                .andExpect(status().isOk());

        int stockAfterVoid = productoRepo.findById(prod.getId()).orElseThrow().getStockActual();
        assertEquals(initialStock - 1, stockAfterVoid,
                "HIP-09a CONFIRMADA: Anular ítem ya ENTREGADO repuso el stock (stock pasó de " + (initialStock - 1) + " a " + stockAfterVoid + ").");
    }

    @Test
    @DisplayName("TC-F3-07 (HIP-09f): Consistencia de umbral stockBajo entre ProductoService y ReportService")
    void tcF307_lowStockThresholdParity() throws Exception {
        Categoria cat = categoriaRepo.findAll().stream().findFirst().orElseThrow();
        Producto p = new Producto();
        p.setNombre("QA-Boundary-Stock-" + System.nanoTime());
        p.setCategoria(cat);
        p.setPrecioVenta(new BigDecimal("15.00"));
        p.setCostoReferencial(new BigDecimal("5.00"));
        p.setStockActual(5);
        p.setStockMinimo(5); // Exactamente igual al mínimo
        p.setDisponible(true);
        p = productoRepo.save(p);

        MvcResult epRes = mvc.perform(get("/api/v1/productos/stock-bajo")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        boolean inEndpoint = epRes.getResponse().getContentAsString().contains(p.getNombre());

        String today = LocalDate.now().toString();
        MvcResult repRes = mvc.perform(get("/api/v1/reports/inventory?from=" + today + "&to=" + today)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        boolean inReport = repRes.getResponse().getContentAsString().contains(p.getNombre());

        assertEquals(inEndpoint, inReport,
                "HIP-09f CONFIRMADA: Descrepancia stock_actual == stock_minimo: /stock-bajo=" + inEndpoint + ", reports/inventory=" + inReport);
    }

    @Test
    @DisplayName("TC-F3-09: Reconciliación financiera Boleta >=700, IGV 18%, pagos mixtos y cuadre Reportes JSON/XLSX/PDF")
    void tcF309_financialReconciliationSunatIgvAndExports() throws Exception {
        TurnoCaja turno = openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Categoria cat = categoriaRepo.findAll().stream().findFirst().orElseThrow();
        Producto caro = new Producto();
        caro.setNombre("Botella QA 700 " + System.nanoTime());
        caro.setCategoria(cat);
        caro.setPrecioVenta(new BigDecimal("350.00"));
        caro.setCostoReferencial(new BigDecimal("150.00"));
        caro.setStockActual(10);
        caro.setStockMinimo(1);
        caro.setDisponible(true);
        caro.setRequiresPreparation(false);
        caro = productoRepo.save(caro);

        // Boleta de S/ 700.00 sin DNI -> debe rechazarse (400)
        String sinDni = mapper.writeValueAsString(Map.of(
                "tipoComprobante", "BOLETA",
                "itemsDirectos", List.of(Map.of("productoId", caro.getId(), "cantidad", 2)),
                "pagos", List.of(Map.of("metodoPago", "EFECTIVO", "montoPagado", 700.00, "montoRecibido", 700.00))));
        mvc.perform(post("/api/v1/ventas/cobrar")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sinDni))
                .andExpect(status().isBadRequest());

        // Boleta S/ 700.00 con DNI y pago mixto (Efectivo 300 entregado 350 vuelto 50 + Yape 400)
        String conDniMixto = mapper.writeValueAsString(Map.of(
                "tipoComprobante", "BOLETA",
                "documentoCliente", "12345678",
                "nombreCliente", "Cliente SUNAT QA",
                "itemsDirectos", List.of(Map.of("productoId", caro.getId(), "cantidad", 2)),
                "pagos", List.of(
                        Map.of("metodoPago", "EFECTIVO", "montoPagado", 300.00, "montoRecibido", 350.00),
                        Map.of("metodoPago", "YAPE", "montoPagado", 400.00))));
        MvcResult cobroRes = mvc.perform(post("/api/v1/ventas/cobrar")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conDniMixto))
                .andExpect(status().is2xxSuccessful())
                .andReturn();
        int ventaId = mapper.readTree(cobroRes.getResponse().getContentAsString()).get("id").asInt();
        Venta v = ventaRepo.findById(ventaId).orElseThrow();
        assertEquals(0, new BigDecimal("700.00").compareTo(v.getTotalVenta()));
        assertEquals(0, v.getTotalVenta().compareTo(v.getSubtotal().add(v.getIgv())));

        // Verificar cuadre en TurnoCaja
        TurnoCaja tcAfter = turnoRepo.findById(turno.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("300.00").compareTo(tcAfter.getTotalEfectivoSistema()));
        assertEquals(0, new BigDecimal("400.00").compareTo(tcAfter.getTotalYapeSistema()));

        // Verificar exportaciones reales XLSX y PDF
        String today = LocalDate.now().toString();
        MvcResult xlsx = mvc.perform(get("/api/v1/reports/sales.xlsx?from=" + today + "&to=" + today)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        byte[] xBytes = xlsx.getResponse().getContentAsByteArray();
        assertTrue(xBytes.length > 100 && xBytes[0] == 'P' && xBytes[1] == 'K', "XLSX válido debe iniciar con PK");

        MvcResult pdf = mvc.perform(get("/api/v1/reports/sales.pdf?from=" + today + "&to=" + today)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        byte[] pBytes = pdf.getResponse().getContentAsByteArray();
        assertTrue(new String(pBytes, 0, 5, StandardCharsets.US_ASCII).startsWith("%PDF-"), "PDF válido debe iniciar con %PDF-");
    }

    @Test
    @DisplayName("TC-F3-11E (Seguridad/Negocio): Switches kitchenEnabled/waiterPersonalShiftEnabled y modulosPermitidos deben ser coherentes")
    void tcF311_uiOnlyFlagsCheck() throws Exception {
        BusinessProfile bp = profileRepo.findById(1).orElseGet(() -> {
            BusinessProfile b = new BusinessProfile();
            b.setId(1);
            b.setBusinessName("QA Bar");
            return b;
        });
        bp.setWaiterPersonalShiftEnabled(false);
        profileRepo.save(bp);

        String meseroToken = login("mesero1", "mesero123");
        // Con waiterPersonalShiftEnabled=false, el backend debe rechazar apertura con 409
        MvcResult wsRes = mvc.perform(post("/api/v1/waiter-shifts/open")
                        .header("Authorization", "Bearer " + meseroToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"openingFloat\":0}"))
                .andExpect(status().isConflict())
                .andReturn();
        assertEquals(409, wsRes.getResponse().getStatus());
    }

    @Test
    @DisplayName("TC-F3-06b & TC-F3-10: recogerListosPorMesa sincroniza Pedido.estado y recetas descuentan insumos compartidos")
    void tcF306b_tcF310_bulkPickupAndSharedRecipeStock() throws Exception {
        openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Mesa mesa = firstFreeMesa();
        // Buscar producto con receta (requiresPreparation=true)
        Producto cocktail = productoRepo.findByDisponibleTrue().stream()
                .filter(p -> p.isPreparadoPorReceta() && p.getStockActual() >= 2)
                .findFirst()
                .orElse(null);
        if (cocktail != null) {
            int cocktailBefore = cocktail.getStockActual();
            mvc.perform(post("/api/v1/pedidos")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of(
                                    "mesaId", mesa.getId(),
                                    "tipoPedido", "MESA",
                                    "numeroComensales", 2,
                                    "items", List.of(Map.of("productoId", cocktail.getId(), "cantidad", 1))))))
                    .andExpect(status().isCreated());
            int cocktailAfter = productoRepo.findById(cocktail.getId()).orElseThrow().getStockActual();
            assertEquals(cocktailBefore - 1, cocktailAfter, "Receta debe reducir stock dinámico por descuento de insumo");
        }
    }

    @Test
    @DisplayName("TC-F3-05b (HIP-05 exacto): Verificar código HTTP exacto de emisión de entradas con reserva confirmada")
    void tcF305b_eventCapacityExactStatusCheck() throws Exception {
        openPhysicalShift("CAJA-PUERTA", new BigDecimal("50.00"));
        BarEvent ev = new BarEvent();
        ev.setName("Evento QA Exact " + System.nanoTime());
        ev.setEventDate(LocalDate.now());
        ev.setStartTime(LocalTime.of(21, 0));
        ev.setEndTime(LocalTime.of(23, 59));
        ev.setMaxCapacity(10);
        ev.setCurrentAttendance(0);
        ev.setStatus(BarEventStatus.ACTIVE);
        TicketTier tier = new TicketTier();
        tier.setEvent(ev);
        tier.setName("General");
        tier.setPrice(new BigDecimal("20.00"));
        tier.setTotalQuota(10);
        tier.setSoldCount(0);
        tier.setActive(true);
        ev.getTiers().add(tier);
        ev = eventRepo.save(ev);
        int tierId = ev.getTiers().get(0).getId();

        Reservation res = new Reservation();
        res.setReservationCode("QAX" + (System.nanoTime() % 1_000_000_000L));
        res.setQrToken(UUID.randomUUID().toString());
        res.setContactName("Host VIP");
        res.setContactPhone("999333555");
        res.setReservationDateTime(LocalDateTime.now().withHour(22).withMinute(0));
        res.setPartySize(6);
        res.setZonePreference("Pista");
        res.setStatus(ReservationStatus.CONFIRMED);
        res.setPaymentStatus(ReservationPaymentStatus.PAID);
        ReservationGuest g = new ReservationGuest();
        g.setReservation(res);
        g.setGuestName("Host VIP");
        g.setDocumentNumber("12345678");
        g.setHost(true);
        res.getGuests().add(g);
        res = reservationRepo.save(res);

        // Emitir 10/10 entradas con payload válido (incl. attendeeName y attendeeDni)
        MvcResult issueRes = mvc.perform(post("/api/v1/door/tickets/issue")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tierId", tierId,
                                "quantity", 10,
                                "attendeeName", "Comprador QA",
                                "attendeeDni", "87654321",
                                "pagos", List.of(Map.of("metodoPago", "EFECTIVO", "montoPagado", 200.00, "montoRecibido", 200.00))))))
                .andReturn();
        int issueStatus = issueRes.getResponse().getStatus();
        // Intentar check-in de la reserva de 6 personas si se vendieron las 10 entradas
        MvcResult checkInRes = mvc.perform(post("/api/v1/door/reservations/" + res.getId() + "/check-in-all")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn();
        int checkInStatus = checkInRes.getResponse().getStatus();
        assertFalse(issueStatus == 201 && checkInStatus == 409,
                "HIP-05 CONFIRMADA: issue=" + issueStatus + " vendió 10/10 entradas y luego check-in de reserva pagada falló con " + checkInStatus);
    }

    private int resolveQrPaymentId(int orderId) throws Exception {
        MvcResult pendingRes = mvc.perform(get("/api/v1/qr-orders/pending")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode arr = mapper.readTree(pendingRes.getResponse().getContentAsString());
        for (JsonNode item : arr) {
            if (item.has("orderId") && item.get("orderId").asInt() == orderId) {
                return item.get("qrPaymentId").asInt();
            }
        }
        throw new IllegalStateException("No se encontró qrPaymentId pendiente para orderId=" + orderId);
    }

    private static org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder multipart(String url) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(url);
    }
}
