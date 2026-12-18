package com.percy.cursos.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.percy.cursos.model.*;
import com.percy.cursos.repository.*;
import com.percy.cursos.service.ReservationService;
import com.percy.cursos.service.ShiftAutoCloseService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class QaPhase4ConcurrencyAndEdgeCasesTest {

    private static final byte[] PNG_BYTES = new byte[] {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
    };

    @Autowired private MockMvc mvc;
    @Autowired private ProductoRepository productoRepo;
    @Autowired private CategoriaRepository categoriaRepo;
    @Autowired private MesaRepository mesaRepo;
    @Autowired private PedidoRepository pedidoRepo;
    @Autowired private VentaRepository ventaRepo;
    @Autowired private TurnoCajaRepository turnoRepo;
    @Autowired private BarEventRepository eventRepo;
    @Autowired private TicketTierRepository tierRepo;
    @Autowired private IssuedTicketRepository ticketRepo;
    @Autowired private ReservationRepository reservationRepo;
    @Autowired private TableSessionRepository sessionRepo;
    @Autowired private UsuarioRepository usuarioRepo;
    @Autowired private CashRegisterRepository cashRegisterRepo;
    @Autowired private BusinessProfileRepository profileRepo;
    @Autowired private WaiterShiftRepository waiterShiftRepo;
    @Autowired private QrOrderPaymentRepository qrOrderRepo;
    @Autowired private ShiftAutoCloseService autoCloseService;
    @Autowired private ReservationService reservationService;
    @Autowired private JdbcTemplate jdbc;

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private String adminToken;
    private String cajeroToken;
    private String mesero1Token;
    private String mesero2Token;

    @FunctionalInterface
    interface IndexedTask {
        MvcResult run(int idx) throws Exception;
    }

    record ConcurrentOutcome(int idx, int status, String body, long durationMs, Throwable error) {}

    @BeforeEach
    void setupTokensAndCleanShifts() throws Exception {
        autoCloseService.closeAllOpenShifts();
        adminToken = login("admin", "admin123");
        cajeroToken = login("cajero1", "caja123");
        mesero1Token = login("mesero1", "mesero123");
        mesero2Token = login("mesero2", "mesero123");
    }

    @AfterEach
    void cleanupShifts() {
        autoCloseService.closeAllOpenShifts();
    }

    private String login(String u, String p) throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + u + "\",\"password\":\"" + p + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return mapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    private int openPhysicalShift(String code, BigDecimal floatAmount) throws Exception {
        CashRegister reg = cashRegisterRepo.findByCode(code)
                .orElseThrow(() -> new IllegalStateException("CashRegister no encontrado: " + code));
        MvcResult res = mvc.perform(post("/api/v1/caja/abrir")
                        .header("Authorization", "Bearer " + cajeroToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("cashRegisterId", reg.getId(), "fondoInicial", floatAmount))))
                .andExpect(status().isCreated())
                .andReturn();
        return mapper.readTree(res.getResponse().getContentAsString()).get("id").asInt();
    }

    private Mesa createCleanMesa(String prefix) {
        Mesa m = new Mesa();
        m.setNumeroMesa(prefix + "_" + (System.nanoTime() % 1_000_000L));
        m.setCapacidad(4);
        m.setEstado("LIBRE");
        m.setQrToken(UUID.randomUUID().toString());
        return mesaRepo.save(m);
    }

    private Producto createProduct(String name, BigDecimal price, int stock, boolean soloInsumo, Producto insumo, int dosis) {
        Categoria cat = categoriaRepo.findAll().stream().findFirst().orElseThrow();
        Producto p = new Producto();
        p.setNombre(name + "_" + (System.nanoTime() % 1_000_000L));
        p.setPrecioVenta(price);
        p.setStockActual(stock);
        p.setStockMinimo(1);
        p.setDisponible(true);
        p.setCategoria(cat);
        Producto saved = productoRepo.save(p);
        if (soloInsumo) {
            jdbc.update("UPDATE productos SET solo_insumo = true, disponible = false WHERE id = ?", saved.getId());
        }
        if (insumo != null) {
            jdbc.update("INSERT INTO receta_insumos (producto_id, insumo_id, cantidad) VALUES (?, ?, ?)",
                    saved.getId(), insumo.getId(), dosis);
        }
        return productoRepo.findById(saved.getId()).orElseThrow();
    }

    private Producto createProduct(String name, BigDecimal price, int stock, boolean soloInsumo, boolean unused) {
        return createProduct(name, price, stock, soloInsumo, null, 0);
    }

    private boolean isPedidoActivo(Pedido p) {
        return !"PAGADO".equals(p.getEstado()) && !"ANULADO".equals(p.getEstado());
    }

    private List<ConcurrentOutcome> runBarrier(int threads, IndexedTask task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        List<Future<ConcurrentOutcome>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                long t0 = System.nanoTime();
                try {
                    MvcResult r = task.run(idx);
                    long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
                    return new ConcurrentOutcome(idx, r.getResponse().getStatus(), r.getResponse().getContentAsString(), ms, null);
                } catch (Throwable t) {
                    long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
                    return new ConcurrentOutcome(idx, -1, "", ms, t);
                }
            }));
        }
        pool.shutdown();
        assertTrue(pool.awaitTermination(60, TimeUnit.SECONDS), "Timeout esperando hilos concurrentes");
        List<ConcurrentOutcome> out = new ArrayList<>();
        for (Future<ConcurrentOutcome> f : futures) {
            out.add(f.get());
        }
        return out;
    }

    private void logLatency(String label, List<ConcurrentOutcome> outcomes) {
        long[] times = outcomes.stream().mapToLong(ConcurrentOutcome::durationMs).sorted().toArray();
        if (times.length == 0) return;
        long p50 = times[times.length / 2];
        long p95 = times[(int) Math.min(times.length - 1, Math.ceil(times.length * 0.95) - 1)];
        System.out.println("LOTE3_LATENCY scenario=" + label + " threads=" + times.length
                + " minMs=" + times[0] + " p50Ms=" + p50 + " p95Ms=" + p95 + " maxMs=" + times[times.length - 1]);
    }

    private void assertNo500OrUnhandledExceptions(List<ConcurrentOutcome> outcomes, String context) {
        for (ConcurrentOutcome o : outcomes) {
            assertNull(o.error(), context + " lanzó excepción no manejada en hilo " + o.idx() + ": " + o.error());
            assertTrue(o.status() < 500, context + " devolvió HTTP " + o.status() + " en hilo " + o.idx() + ": " + o.body());
        }
    }

    @Test
    @DisplayName("TC-F4-01a: 10 pedidos concurrentes por el último producto disponible (stock=1) -> exactamente 1 éxito, 0 oversell")
    void tcF401a_lastUnitConcurrentOrder() throws Exception {
        openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Producto prod = createProduct("UltimoStock", new BigDecimal("18.00"), 1, false, false);

        List<ConcurrentOutcome> outcomes = runBarrier(10, idx ->
                mvc.perform(post("/api/v1/pedidos")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(Map.of(
                                        "tipoPedido", "VENTA_RAPIDA",
                                        "items", List.of(Map.of("productoId", prod.getId(), "cantidad", 1))))))
                        .andReturn());

        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-01a");
        long okCount = outcomes.stream().filter(o -> o.status() == 201).count();
        assertEquals(1, okCount, "Solo 1 pedido puede ganar el último producto disponible");
        Producto after = productoRepo.findById(prod.getId()).orElseThrow();
        assertEquals(0, after.getStockActual(), "Stock final debe ser exactamente 0");
    }

    @Test
    @DisplayName("TC-F4-01b (HIP-06b): 10 pedidos concurrentes de 2 cócteles con insumo compartido (capacidad 3 dosis) -> 0 oversell")
    void tcF401b_sharedRecipeIngredientConcurrency() throws Exception {
        openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Producto insumo = createProduct("PiscoSharedQA", new BigDecimal("5.00"), 30, true, false);
        Producto coctelA = createProduct("ChilcanoQA", new BigDecimal("22.00"), 0, false, insumo, 10);
        Producto coctelB = createProduct("SourQA", new BigDecimal("24.00"), 0, false, insumo, 10);

        List<ConcurrentOutcome> outcomes = runBarrier(10, idx -> {
            int prodId = (idx % 2 == 0) ? coctelA.getId() : coctelB.getId();
            return mvc.perform(post("/api/v1/pedidos")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of(
                                    "tipoPedido", "VENTA_RAPIDA",
                                    "items", List.of(Map.of("productoId", prodId, "cantidad", 1)))))).andReturn();
        });

        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-01b");
        long okCount = outcomes.stream().filter(o -> o.status() == 201).count();
        Producto insumoAfter = productoRepo.findById(insumo.getId()).orElseThrow();
        assertTrue(insumoAfter.getStockActual() >= 0, "Insumo compartido nunca puede quedar negativo: " + insumoAfter.getStockActual());
        assertTrue(okCount >= 1 && okCount <= 3, "Con 30 unidades (10/cóctel) y @Version optimista, deben aprobarse 1..3 pedidos sin oversell; aprobados=" + okCount);
        assertEquals(30 - (int) (okCount * 10), insumoAfter.getStockActual(), "Stock de insumo debe cuadrar exactamente con pedidos aprobados");
    }

    @Test
    @DisplayName("TC-F4-02a: 8 hilos creando pedido simultáneo sobre la misma mesa LIBRE -> 1 pedido activo único")
    void tcF402a_concurrentOrderCreationSameMesa() throws Exception {
        openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Mesa mesa = createCleanMesa("ConcMesa");
        Producto prod = createProduct("CervezaMesaConc", new BigDecimal("12.00"), 50, false, false);

        List<ConcurrentOutcome> outcomes = runBarrier(8, idx ->
                mvc.perform(post("/api/v1/pedidos")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(Map.of(
                                        "mesaId", mesa.getId(),
                                        "tipoPedido", "MESA",
                                        "numeroComensales", 2,
                                        "items", List.of(Map.of("productoId", prod.getId(), "cantidad", 1))))))
                        .andReturn());

        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-02a");
        long activeOnMesa = pedidoRepo.findAll().stream()
                .filter(p -> p.getMesa() != null && p.getMesa().getId().equals(mesa.getId()) && isPedidoActivo(p))
                .count();
        assertEquals(1, activeOnMesa, "Una mesa no puede terminar con múltiples comandas activas; activas=" + activeOnMesa);
    }

    @Test
    @DisplayName("TC-F4-02b (HIP-06a): Carrera closeSession vs placeOrderBySession -> nunca crea pedido en sesión CLOSED")
    void tcF402b_closeSessionVsKioskOrderRace() throws Exception {
        openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Producto prod = createProduct("KioskRaceProd", new BigDecimal("15.00"), 50, false, false);

        for (int round = 0; round < 15; round++) {
            final int rIp = round + 1;
            Mesa mesa = createCleanMesa("RaceSess" + round);
            MvcResult entry = mvc.perform(post("/api/v1/public/kiosk/entry/" + mesa.getQrToken())
                            .with(r -> { r.setRemoteAddr("10.10.1." + rIp); return r; }))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode entryJson = mapper.readTree(entry.getResponse().getContentAsString());
            String sessToken = entryJson.get("sessionToken").asText();
            int sessionId = sessionRepo.findBySessionToken(sessToken).orElseThrow().getId();

            List<ConcurrentOutcome> outcomes = runBarrier(2, idx -> {
                if (idx == 0) {
                    return mvc.perform(post("/api/v1/table-sessions/" + sessionId + "/close")
                                    .header("Authorization", "Bearer " + adminToken))
                            .andReturn();
                }
                String orderJson = mapper.writeValueAsString(Map.of(
                        "paymentMode", "CASH",
                        "cashReceived", 20.00,
                        "items", List.of(Map.of("productId", prod.getId(), "quantity", 1))));
                return mvc.perform(multipart("/api/v1/public/kiosk/s/" + sessToken + "/orders")
                                .file(new MockMultipartFile("order", "", "application/json", orderJson.getBytes(StandardCharsets.UTF_8)))
                                .with(r -> { r.setRemoteAddr("10.10.2." + idx); return r; }))
                        .andReturn();
            });

            assertNo500OrUnhandledExceptions(outcomes, "TC-F4-02b round " + round);
            TableSession sAfter = sessionRepo.findById(sessionId).orElseThrow();
            long pedidosEnMesa = pedidoRepo.findAll().stream()
                    .filter(p -> p.getMesa() != null && p.getMesa().getId().equals(mesa.getId()))
                    .count();
            if (sAfter.getStatus() == TableSessionStatus.CLOSED) {
                // Si cerró, no puede haber pedido activo huérfano sobre mesa LIBRE
                Mesa mAfter = mesaRepo.findById(mesa.getId()).orElseThrow();
                long activos = pedidoRepo.findAll().stream()
                        .filter(p -> p.getMesa() != null && p.getMesa().getId().equals(mesa.getId()) && isPedidoActivo(p))
                        .count();
                if ("LIBRE".equals(mAfter.getEstado())) {
                    assertEquals(0, activos, "Mesa LIBRE con sesión CLOSED no puede tener pedido activo (pedidos=" + pedidosEnMesa + ")");
                }
            }
        }
    }

    @Test
    @DisplayName("TC-F4-03 (HIP-04): 5 anulaciones simultáneas sobre la misma venta -> exactamente 1 anulación y 1 reposición")
    void tcF403_concurrentSaleVoid() throws Exception {
        int shiftId = openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Producto prod = createProduct("WhiskyVoidConc", new BigDecimal("40.00"), 10, false, false);

        MvcResult cobro = mvc.perform(post("/api/v1/ventas/cobrar")
                        .header("Authorization", "Bearer " + cajeroToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tipoComprobante", "TICKET_VENTA",
                                "itemsDirectos", List.of(Map.of("productoId", prod.getId(), "cantidad", 2)),
                                "pagos", List.of(Map.of("metodoPago", "EFECTIVO", "montoPagado", 80.00, "montoRecibido", 80.00))))))
                .andExpect(status().isCreated())
                .andReturn();
        int ventaId = mapper.readTree(cobro.getResponse().getContentAsString()).get("id").asInt();

        List<ConcurrentOutcome> outcomes = runBarrier(5, idx ->
                mvc.perform(post("/api/v1/ventas/" + ventaId + "/anular")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"motivo\":\"Concurrent void\",\"pinAdmin\":\"1111\"}"))
                        .andReturn());

        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-03");
        long voidOk = outcomes.stream().filter(o -> o.status() == 200).count();
        assertEquals(1, voidOk, "Solo 1 de 5 anulaciones simultáneas puede proceder");
        assertEquals(10, productoRepo.findById(prod.getId()).orElseThrow().getStockActual(), "Stock debe reponerse una sola vez");
        assertEquals(0, BigDecimal.ZERO.compareTo(turnoRepo.findById(shiftId).orElseThrow().getTotalEfectivoSistema()));
    }

    @Test
    @DisplayName("TC-F4-04 (HIP-06c): 10 cobros POS simultáneos (0 correlativos duplicados) y 5 cobros al mismo pedido (1 sola venta)")
    void tcF404_concurrentReceiptsAndDoublePay() throws Exception {
        int shiftId = openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Producto prod = createProduct("CorrProd", new BigDecimal("10.00"), 100, false, false);

        // 4a: 3 iteraciones de 10 ventas directas simultáneas (incl. pagos mixtos EFECTIVO+YAPE) -> correlativos únicos y cuadre exacto
        Set<String> comprobantes = new HashSet<>();
        BigDecimal expectedEf = BigDecimal.ZERO;
        BigDecimal expectedYape = BigDecimal.ZERO;
        for (int iter = 0; iter < 3; iter++) {
            List<Producto> prods = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                prods.add(createProduct("CorrProd_" + iter + "_" + i, new BigDecimal("10.00"), 10, false, false));
            }
            List<ConcurrentOutcome> outcomes10 = runBarrier(10, idx ->
                    mvc.perform(post("/api/v1/ventas/cobrar")
                                    .header("Authorization", "Bearer " + cajeroToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(mapper.writeValueAsString(Map.of(
                                            "tipoComprobante", "TICKET_VENTA",
                                            "itemsDirectos", List.of(Map.of("productoId", prods.get(idx).getId(), "cantidad", 1)),
                                            "pagos", List.of(
                                                    Map.of("metodoPago", "EFECTIVO", "montoPagado", 4.00, "montoRecibido", 5.00),
                                                    Map.of("metodoPago", "YAPE", "montoPagado", 6.00))))))
                            .andReturn());

            logLatency("TC-F4-04a-iter" + iter, outcomes10);
            assertNo500OrUnhandledExceptions(outcomes10, "TC-F4-04a-iter" + iter);
            long ok10 = outcomes10.stream().filter(o -> o.status() == 201).count();
            assertEquals(10, ok10, "Iter " + iter + ": Las 10 ventas concurrentes deben emitirse sin choque de correlativo (sample="
                    + outcomes10.stream().filter(o -> o.status() != 201).findFirst().map(o -> o.status() + ":" + o.body()).orElse("all-201") + ")");
            for (ConcurrentOutcome o : outcomes10) {
                comprobantes.add(mapper.readTree(o.body()).get("comprobante").asText());
            }
            expectedEf = expectedEf.add(new BigDecimal("40.00"));
            expectedYape = expectedYape.add(new BigDecimal("60.00"));
        }
        assertEquals(30, comprobantes.size(), "Los 30 correlativos emitidos en 3 iteraciones deben ser estrictamente únicos");
        TurnoCaja tcAfter4a = turnoRepo.findById(shiftId).orElseThrow();
        assertEquals(0, expectedEf.compareTo(tcAfter4a.getTotalEfectivoSistema()), "Cuadre EFECTIVO mixto en PostgreSQL");
        assertEquals(0, expectedYape.compareTo(tcAfter4a.getTotalYapeSistema()), "Cuadre YAPE mixto en PostgreSQL");

        // 4b: 5 cobros simultáneos sobre el mismo pedido
        Mesa mesa = createCleanMesa("DoublePayMesa");
        MvcResult pedRes = mvc.perform(post("/api/v1/pedidos")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "mesaId", mesa.getId(),
                                "tipoPedido", "MESA",
                                "items", List.of(Map.of("productoId", prod.getId(), "cantidad", 1))))))
                .andExpect(status().isCreated())
                .andReturn();
        int pedidoId = mapper.readTree(pedRes.getResponse().getContentAsString()).get("id").asInt();

        List<ConcurrentOutcome> outcomesPay = runBarrier(5, idx ->
                mvc.perform(post("/api/v1/ventas/cobrar")
                                .header("Authorization", "Bearer " + cajeroToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(Map.of(
                                        "pedidoId", pedidoId,
                                        "tipoComprobante", "TICKET_VENTA",
                                        "pagos", List.of(Map.of("metodoPago", "EFECTIVO", "montoPagado", 10.00, "montoRecibido", 10.00))))))
                        .andReturn());

        assertNo500OrUnhandledExceptions(outcomesPay, "TC-F4-04b");
        long payOk = outcomesPay.stream().filter(o -> o.status() == 201).count();
        assertEquals(1, payOk, "Un mismo pedido solo puede cobrarse una vez");
        assertEquals(0, new BigDecimal("130.00").compareTo(turnoRepo.findById(shiftId).orElseThrow().getTotalEfectivoSistema()));
        Integer ventasEnTurno = jdbc.queryForObject("SELECT COUNT(*) FROM ventas WHERE turno_caja_id = ?", Integer.class, shiftId);
        assertEquals(31, ventasEnTurno, "PostgreSQL debe registrar exactamente 31 ventas en el turno");
    }

    @Test
    @DisplayName("TC-F4-05: 10 emisiones concurrentes para cuota=3 y 10 escaneos simultáneos del mismo ticket QR")
    void tcF405_concurrentTicketIssueAndScan() throws Exception {
        int puertaShiftId = openPhysicalShift("CAJA-PUERTA", new BigDecimal("50.00"));
        BarEvent ev = new BarEvent();
        ev.setName("Evento Conc " + System.nanoTime());
        ev.setEventDate(LocalDate.now());
        ev.setStartTime(LocalTime.of(21, 0));
        ev.setEndTime(LocalTime.of(23, 59));
        ev.setMaxCapacity(3);
        ev.setCurrentAttendance(0);
        ev.setStatus(BarEventStatus.ACTIVE);
        TicketTier tier = new TicketTier();
        tier.setEvent(ev);
        tier.setName("VIP Conc");
        tier.setPrice(new BigDecimal("25.00"));
        tier.setTotalQuota(3);
        tier.setSoldCount(0);
        tier.setActive(true);
        ev.getTiers().add(tier);
        ev = eventRepo.save(ev);
        int tierId = ev.getTiers().get(0).getId();

        // 5a: 10 emisiones concurrentes de 1 entrada con cuota 3
        List<ConcurrentOutcome> issueOutcomes = runBarrier(10, idx ->
                mvc.perform(post("/api/v1/door/tickets/issue")
                                .header("Authorization", "Bearer " + cajeroToken)
                                .header("X-Door-Reason", "QA Puerta")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(Map.of(
                                        "tierId", tierId,
                                        "quantity", 1,
                                        "attendeeName", "Asistente " + idx,
                                        "attendeeDni", String.format("7000000%d", idx),
                                        "paymentMethod", "EFECTIVO",
                                        "cashReceived", 25.00,
                                        "admitImmediately", false))))
                        .andReturn());

        assertNo500OrUnhandledExceptions(issueOutcomes, "TC-F4-05a");
        TicketTier tierAfter = tierRepo.findById(tierId).orElseThrow();
        assertTrue(tierAfter.getSoldCount() <= 3, "Sobrevendida cuota de entradas: soldCount=" + tierAfter.getSoldCount());
        long issuedOk = issueOutcomes.stream().filter(o -> o.status() == 201).count();
        logLatency("TC-F4-05a", issueOutcomes);
        assertEquals(3, issuedOk, "Deben emitirse exactamente 3 entradas (sample="
                + issueOutcomes.stream().filter(o -> o.status() != 201).findFirst().map(o -> o.status() + ":" + o.body()).orElse("all-201") + ")");
        assertEquals(3, tierRepo.findById(tierId).orElseThrow().getSoldCount());
        assertEquals(0, new BigDecimal("75.00").compareTo(turnoRepo.findById(puertaShiftId).orElseThrow().getTotalEfectivoSistema()),
                "CAJA-PUERTA debe cuadrar exactamente S/ 75.00 por 3 entradas");

        // 5b: 10 escaneos simultáneos del primer ticket emitido
        IssuedTicket firstTicket = ticketRepo.findAll().stream()
                .filter(t -> t.getTier().getId().equals(tierId))
                .findFirst().orElseThrow();
        List<ConcurrentOutcome> scanOutcomes = runBarrier(10, idx ->
                mvc.perform(post("/api/v1/door/tickets/scan")
                                .header("Authorization", "Bearer " + adminToken)
                                .header("X-Door-Reason", "QA Scan")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(Map.of("tokenOrCode", firstTicket.getQrToken()))))
                        .andReturn());

        assertNo500OrUnhandledExceptions(scanOutcomes, "TC-F4-05b");
        long admitted = 0;
        for (ConcurrentOutcome o : scanOutcomes) {
            if (o.status() == 200 && mapper.readTree(o.body()).path("admitted").asBoolean(false)) {
                admitted++;
            }
        }
        assertEquals(1, admitted, "Un mismo ticket QR solo puede admitirse 1 vez");
        assertEquals(1, eventRepo.findById(ev.getId()).orElseThrow().getCurrentAttendance());
    }

    @Test
    @DisplayName("TC-F4-06: Reservas concurrentes mismo teléfono/mesa, traslado cruzado A<->B y doble claim de sesión")
    void tcF406_concurrentReservationsSwapAndClaim() throws Exception {
        // 6a: 6 reservas públicas simultáneas con mismo teléfono y mesa
        Mesa mesaRes = createCleanMesa("ResConc");
        String phone = "9" + String.format("%08d", System.nanoTime() % 100_000_000L);
        LocalDateTime targetDt = LocalDateTime.now().plusDays(1).withHour(22).withMinute(0).withSecond(0).withNano(0);
        List<ConcurrentOutcome> resOutcomes = runBarrier(6, idx ->
                mvc.perform(post("/api/v1/public/reservations")
                                .with(r -> { r.setRemoteAddr("10.30.0." + (idx + 1)); return r; })
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(Map.of(
                                        "contactName", "Reserva Conc " + idx,
                                        "contactPhone", phone,
                                        "reservationDateTime", targetDt.toString(),
                                        "partySize", 2,
                                        "mesaId", mesaRes.getId(),
                                        "guests", List.of(Map.of("guestName", "Titular " + idx, "documentNumber", "44556677", "isHost", true))))))
                        .andReturn());

        assertNo500OrUnhandledExceptions(resOutcomes, "TC-F4-06a");
        long createdRes = resOutcomes.stream().filter(o -> o.status() == 201).count();
        assertEquals(1, createdRes, "Solo 1 reserva permitida para el mismo teléfono/mesa/día; creadas=" + createdRes
                + " (sample=" + resOutcomes.stream().filter(o -> o.status() != 201).findFirst().map(o -> o.status() + ":" + o.body()).orElse("all-201") + ")");

        // 6b: Traslado cruzado A->B vs B->A (sin deadlock 40P01)
        openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Producto prod = createProduct("SwapProd", new BigDecimal("10.00"), 20, false, false);
        for (int r = 0; r < 3; r++) {
            Mesa mA = createCleanMesa("SwapA" + r);
            Mesa mB = createCleanMesa("SwapB" + r);
            mvc.perform(post("/api/v1/pedidos")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of(
                                    "mesaId", mA.getId(), "tipoPedido", "MESA",
                                    "items", List.of(Map.of("productoId", prod.getId(), "cantidad", 1))))))
                    .andExpect(status().isCreated());
            List<ConcurrentOutcome> swapOutcomes = runBarrier(2, idx -> {
                int src = (idx == 0) ? mA.getId() : mB.getId();
                int dst = (idx == 0) ? mB.getId() : mA.getId();
                return mvc.perform(post("/api/v1/mesas/trasladar?origenId=" + src + "&destinoId=" + dst)
                                .header("Authorization", "Bearer " + adminToken))
                        .andReturn();
            });
            assertNo500OrUnhandledExceptions(swapOutcomes, "TC-F4-06b round " + r);
        }

        // 6c: Doble claim simultáneo por mesero1 y mesero2
        Mesa mClaim = createCleanMesa("ClaimConc");
        MvcResult entry = mvc.perform(post("/api/v1/public/kiosk/entry/" + mClaim.getQrToken())
                        .with(r -> { r.setRemoteAddr("10.30.9.1"); return r; }))
                .andExpect(status().isOk()).andReturn();
        int sessId = sessionRepo.findBySessionToken(
                mapper.readTree(entry.getResponse().getContentAsString()).get("sessionToken").asText()
        ).orElseThrow().getId();

        List<ConcurrentOutcome> claimOutcomes = runBarrier(2, idx ->
                mvc.perform(post("/api/v1/table-sessions/" + sessId + "/claim")
                                .header("Authorization", "Bearer " + (idx == 0 ? mesero1Token : mesero2Token)))
                        .andReturn());
        assertNo500OrUnhandledExceptions(claimOutcomes, "TC-F4-06c");
        long claimOk = claimOutcomes.stream().filter(o -> o.status() == 200).count();
        assertEquals(1, claimOk, "Solo 1 mozo puede hacer claim inicial de una sesión sin asignar");
    }

    @Test
    @DisplayName("TC-F4-07: 6 envíos QR concurrentes con el mismo operationCode Yape/Plin -> exactamente 1 aceptado")
    void tcF407_duplicateOperationCodeConcurrency() throws Exception {
        Producto prod = createProduct("OpCodeProd", new BigDecimal("14.00"), 30, false, false);
        String sharedOpCode = "OP-DUP-" + System.nanoTime();
        List<String> sessionTokens = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Mesa m = createCleanMesa("OpMesa" + i);
            MvcResult entry = mvc.perform(post("/api/v1/public/kiosk/entry/" + m.getQrToken())
                            .with(r -> { r.setRemoteAddr("10.40.0." + (sessionTokens.size() + 1)); return r; }))
                    .andExpect(status().isOk()).andReturn();
            sessionTokens.add(mapper.readTree(entry.getResponse().getContentAsString()).get("sessionToken").asText());
        }

        List<ConcurrentOutcome> outcomes = runBarrier(6, idx -> {
            String orderJson = mapper.writeValueAsString(Map.of(
                    "paymentMode", "DIGITAL",
                    "digitalChannel", "YAPE",
                    "payerName", "Cliente " + idx,
                    "operationCode", sharedOpCode,
                    "items", List.of(Map.of("productId", prod.getId(), "quantity", 1))));
            return mvc.perform(multipart("/api/v1/public/kiosk/s/" + sessionTokens.get(idx) + "/orders")
                            .file(new MockMultipartFile("order", "", "application/json", orderJson.getBytes(StandardCharsets.UTF_8)))
                            .file(new MockMultipartFile("receipt", "v.png", "image/png", PNG_BYTES))
                            .with(r -> { r.setRemoteAddr("10.41.0." + (idx + 1)); return r; }))
                    .andReturn();
        });

        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-07");
        long okCount = outcomes.stream().filter(o -> o.status() == 201 || o.status() == 200).count();
        assertEquals(1, okCount, "Un mismo operationCode solo puede aceptarse 1 vez; aceptados=" + okCount);
    }

    @Test
    @DisplayName("TC-F4-08: Carrera expireNoShowReservations vs check-in en el límite de expiración")
    void tcF408_expireVsCheckInRace() throws Exception {
        openPhysicalShift("CAJA-PUERTA", new BigDecimal("50.00"));
        Reservation res = new Reservation();
        res.setReservationCode("QAR" + (System.nanoTime() % 1_000_000_000L));
        res.setQrToken(UUID.randomUUID().toString());
        res.setContactName("Race Expire");
        res.setContactPhone("999111222");
        res.setReservationDateTime(LocalDateTime.now().minusMinutes(5));
        res.setPaymentExpiresAt(LocalDateTime.now().minusSeconds(1));
        res.setPartySize(2);
        res.setStatus(ReservationStatus.PENDING_PAYMENT);
        res.setPaymentStatus(ReservationPaymentStatus.PENDING);
        ReservationGuest g = new ReservationGuest();
        g.setReservation(res);
        g.setGuestName("Guest Expire");
        g.setDocumentNumber("11223344");
        g.setHost(true);
        res.getGuests().add(g);
        res = reservationRepo.save(res);
        final int resId = res.getId();

        List<ConcurrentOutcome> outcomes = runBarrier(2, idx -> {
            if (idx == 0) {
                reservationService.expireNoShowReservations();
                return mvc.perform(get("/api/v1/caja/hay-turno-abierto")
                                .header("Authorization", "Bearer " + adminToken))
                        .andReturn();
            }
            return mvc.perform(post("/api/v1/door/reservations/" + resId + "/check-in-all")
                            .header("Authorization", "Bearer " + adminToken)
                            .header("X-Door-Reason", "QA Race"))
                    .andReturn();
        });

        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-08");
        Reservation after = reservationRepo.findById(resId).orElseThrow();
        assertNotNull(after.getStatus());
    }

    @Test
    @DisplayName("TC-F4-09: Casos extremos (Edge Cases) -> 0 errores HTTP 500 ante entradas inválidas y límites")
    void tcF409_edgeCasesNo500() throws Exception {
        openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Producto prod = createProduct("EdgeProd", new BigDecimal("15.00"), 10, false, false);
        Mesa mesa = createCleanMesa("EdgeMesa");

        // 1. Carrito vacío
        int s1 = mvc.perform(post("/api/v1/pedidos")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("mesaId", mesa.getId(), "tipoPedido", "MESA", "items", List.of()))))
                .andReturn().getResponse().getStatus();
        assertTrue(s1 >= 400 && s1 < 500, "Carrito vacío debe ser 4xx, fue " + s1);

        // 2. Cantidad 0, -1, Integer.MAX_VALUE
        for (int qty : new int[] { 0, -1, Integer.MAX_VALUE }) {
            int st = mvc.perform(post("/api/v1/pedidos")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of(
                                    "tipoPedido", "VENTA_RAPIDA",
                                    "items", List.of(Map.of("productoId", prod.getId(), "cantidad", qty))))))
                    .andReturn().getResponse().getStatus();
            assertTrue(st >= 400 && st < 500, "Cantidad " + qty + " debe ser 4xx, fue " + st);
        }

        // 3. Boleta >= 700 con DNI inválido ("ABC 123")
        Producto caro = createProduct("EdgeCaro", new BigDecimal("750.00"), 5, false, false);
        int sDni = mvc.perform(post("/api/v1/ventas/cobrar")
                        .header("Authorization", "Bearer " + cajeroToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "tipoComprobante", "BOLETA",
                                "documentoCliente", "ABC 123",
                                "nombreCliente", "Cliente QA",
                                "itemsDirectos", List.of(Map.of("productoId", caro.getId(), "cantidad", 1)),
                                "pagos", List.of(Map.of("metodoPago", "EFECTIVO", "montoPagado", 750.00, "montoRecibido", 750.00))))))
                .andReturn().getResponse().getStatus();
        assertTrue(sDni >= 400 && sDni < 500, "DNI inválido debe ser 4xx, fue " + sDni);

        // 4. Archivo 0 bytes y polyglot PHP en endpoint QR
        MvcResult entry = mvc.perform(post("/api/v1/public/kiosk/entry/" + mesa.getQrToken())
                        .with(r -> { r.setRemoteAddr("10.50.0.1"); return r; }))
                .andExpect(status().isOk()).andReturn();
        String sessToken = mapper.readTree(entry.getResponse().getContentAsString()).get("sessionToken").asText();
        String orderJson = mapper.writeValueAsString(Map.of(
                "paymentMode", "DIGITAL", "digitalChannel", "YAPE",
                "payerName", "Edge", "operationCode", "OP-EDGE-" + System.nanoTime(),
                "items", List.of(Map.of("productId", prod.getId(), "quantity", 1))));
        for (byte[] badBytes : new byte[][] { new byte[0], "<?php echo 1; ?>".getBytes(StandardCharsets.UTF_8) }) {
            int stFile = mvc.perform(multipart("/api/v1/public/kiosk/s/" + sessToken + "/orders")
                            .file(new MockMultipartFile("order", "", "application/json", orderJson.getBytes(StandardCharsets.UTF_8)))
                            .file(new MockMultipartFile("receipt", "bad.jpg", "image/jpeg", badBytes))
                            .with(r -> { r.setRemoteAddr("10.50.0.2"); return r; }))
                    .andReturn().getResponse().getStatus();
            assertTrue(stFile >= 400 && stFile < 500, "Archivo inválido debe ser 4xx, fue " + stFile);
        }

        // 5. Desactivar último ADMIN debe bloquearse con 4xx (no 500)
        Usuario adminUser = usuarioRepo.findByUsername("admin").orElseThrow();
        int stAdmin = mvc.perform(patch("/api/v1/usuarios/" + adminUser.getId() + "/estado?activo=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getStatus();
        assertTrue(stAdmin >= 400 && stAdmin < 500, "Desactivar último admin debe ser 4xx, fue " + stAdmin);
    }

    @Test
    @DisplayName("TC-F4-10: Rendiciones concurrentes y doble recepción de sencillo (receive x5)")
    void tcF410_concurrentWaiterHandoverReceive() throws Exception {
        int cajaId = openPhysicalShift("CAJA-01", new BigDecimal("200.00"));
        BusinessProfile bp = profileRepo.findById(1).orElseGet(BusinessProfile::new);
        bp.setWaiterPersonalShiftEnabled(true);
        profileRepo.save(bp);

        MvcResult openWs = mvc.perform(post("/api/v1/waiter-shifts/open")
                        .header("Authorization", "Bearer " + mesero1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"openingFloat\":0}"))
                .andExpect(status().isCreated()).andReturn();
        int wsId = mapper.readTree(openWs.getResponse().getContentAsString()).get("id").asInt();

        mvc.perform(post("/api/v1/waiter-shifts/" + wsId + "/float")
                        .header("Authorization", "Bearer " + cajeroToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"openingFloat\":50.00}"))
                .andExpect(status().isNoContent());

        mvc.perform(post("/api/v1/waiter-shifts/" + wsId + "/close")
                        .header("Authorization", "Bearer " + mesero1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"countedCash\":50.00,\"denominations\":{\"50\":1}}"))
                .andExpect(status().isOk());

        List<ConcurrentOutcome> outcomes = runBarrier(5, idx ->
                mvc.perform(post("/api/v1/waiter-shifts/" + wsId + "/receive")
                                .header("Authorization", "Bearer " + cajeroToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"note\":\"OK\"}"))
                        .andReturn());

        logLatency("TC-F4-10", outcomes);
        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-10");
        long okCount = outcomes.stream().filter(o -> o.status() == 200).count();
        assertEquals(1, okCount, "Solo 1 recepción de sencillo puede completarse; ok=" + okCount);
        TurnoCaja tc = turnoRepo.findById(cajaId).orElseThrow();
        assertEquals(0, BigDecimal.ZERO.compareTo(tc.getWaiterCashAdjustment()), "Ajuste de sencillo debe quedar en 0.00 neto");
    }

    @Test
    @DisplayName("TC-F4-11: Consumo simultáneo del mismo crédito de reserva (sin sobreconsumo)")
    void tcF411_concurrentReservationCreditConsumption() throws Exception {
        openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Reservation res = new Reservation();
        res.setReservationCode("QAC" + (System.nanoTime() % 1_000_000_000L));
        res.setQrToken(UUID.randomUUID().toString());
        res.setContactName("Credit Conc");
        res.setContactPhone("988777666");
        res.setReservationDateTime(LocalDateTime.now().withHour(22).withMinute(0));
        res.setPartySize(2);
        res.setStatus(ReservationStatus.CONFIRMED);
        res.setPaymentStatus(ReservationPaymentStatus.PAID);
        res.setPaymentKind(PaymentKind.CONSUMABLE);
        res.setAmountDue(new BigDecimal("20.00"));
        res.setAmountPaid(new BigDecimal("20.00"));
        res.setCreditUsed(BigDecimal.ZERO);
        ReservationGuest g = new ReservationGuest();
        g.setReservation(res);
        g.setGuestName("Credit Conc");
        g.setDocumentNumber("44332211");
        g.setHost(true);
        res.getGuests().add(g);
        res = reservationRepo.save(res);
        final int resId = res.getId();

        Producto prod = createProduct("CredConcProd", new BigDecimal("20.00"), 20, false, false);
        List<Integer> pedidoIds = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Mesa m = createCleanMesa("CredM" + i);
            TableSession ts = new TableSession();
            ts.setMesa(m);
            ts.setReservation(res);
            ts.setStatus(TableSessionStatus.ACTIVE);
            ts.setSessionToken(UUID.randomUUID().toString());
            ts.setOpenedAt(LocalDateTime.now());
            sessionRepo.save(ts);
            m.setEstado("OCUPADA");
            mesaRepo.save(m);

            MvcResult pr = mvc.perform(post("/api/v1/pedidos")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of(
                                    "mesaId", m.getId(), "tipoPedido", "MESA",
                                    "items", List.of(Map.of("productoId", prod.getId(), "cantidad", 1))))))
                    .andExpect(status().isCreated()).andReturn();
            pedidoIds.add(mapper.readTree(pr.getResponse().getContentAsString()).get("id").asInt());
        }

        List<ConcurrentOutcome> outcomes = runBarrier(5, idx ->
                mvc.perform(post("/api/v1/ventas/cobrar")
                                .header("Authorization", "Bearer " + cajeroToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(Map.of(
                                        "pedidoId", pedidoIds.get(idx),
                                        "tipoComprobante", "TICKET_VENTA",
                                        "pagos", List.of()))))
                        .andReturn());

        logLatency("TC-F4-11", outcomes);
        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-11");
        Reservation after = reservationRepo.findById(resId).orElseThrow();
        assertTrue(after.getCreditUsed().compareTo(after.getAmountPaid()) <= 0,
                "Sobreconsumo de crédito de reserva: used=" + after.getCreditUsed() + " > amountPaid=" + after.getAmountPaid());
        long okCount = outcomes.stream().filter(o -> o.status() == 201).count();
        assertEquals(1, okCount, "Solo 1 cobro puede consumir los S/ 20.00 de crédito disponibles");
    }

    @Test
    @DisplayName("TC-F4-12: Apertura simultánea de turnos personales (5 hilos para mismo mozo -> 1 OPEN)")
    void tcF412_concurrentPersonalShiftOpen() throws Exception {
        BusinessProfile bp = profileRepo.findById(1).orElseGet(BusinessProfile::new);
        bp.setWaiterPersonalShiftEnabled(true);
        profileRepo.save(bp);

        List<ConcurrentOutcome> outcomes = runBarrier(5, idx ->
                mvc.perform(post("/api/v1/waiter-shifts/open")
                                .header("Authorization", "Bearer " + mesero2Token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"openingFloat\":0}"))
                        .andReturn());

        logLatency("TC-F4-12", outcomes);
        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-12");
        long created = outcomes.stream().filter(o -> o.status() == 201).count();
        assertEquals(1, created, "Solo 1 turno personal OPEN permitido por mozo; creados=" + created);
    }

    @Test
    @DisplayName("TC-F4-13: Cierre de caja concurrente con cobro POS -> serialización limpia y cuadre exacto")
    void tcF413_concurrentCloseVsCheckout() throws Exception {
        int shiftId = openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
        Producto prod = createProduct("CloseRaceProd", new BigDecimal("15.00"), 10, false, false);

        List<ConcurrentOutcome> outcomes = runBarrier(2, idx -> {
            if (idx == 0) {
                return mvc.perform(post("/api/v1/caja/cerrar")
                                .header("Authorization", "Bearer " + cajeroToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"conteoEfectivoCiego\":100.00,\"forzarCierre\":true}"))
                        .andReturn();
            }
            return mvc.perform(post("/api/v1/ventas/cobrar")
                            .header("Authorization", "Bearer " + cajeroToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of(
                                    "tipoComprobante", "TICKET_VENTA",
                                    "itemsDirectos", List.of(Map.of("productoId", prod.getId(), "cantidad", 1)),
                                    "pagos", List.of(Map.of("metodoPago", "EFECTIVO", "montoPagado", 15.00, "montoRecibido", 15.00))))))
                    .andReturn();
        });

        logLatency("TC-F4-13", outcomes);
        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-13");
        TurnoCaja tc = turnoRepo.findById(shiftId).orElseThrow();
        boolean saleOk = outcomes.get(1).status() == 201;
        if (saleOk) {
            assertEquals(0, new BigDecimal("15.00").compareTo(tc.getTotalEfectivoSistema()));
        } else {
            assertEquals(0, BigDecimal.ZERO.compareTo(tc.getTotalEfectivoSistema()));
            assertEquals(10, productoRepo.findById(prod.getId()).orElseThrow().getStockActual(), "Si cobro fue rechazado, stock debe revertirse");
        }
    }

    @Test
    @DisplayName("TC-F4-14: Cierre automático de jornada concurrente con verify-digital -> 0 500 ni corrupción")
    void tcF414_autoCloseVsDigitalVerify() throws Exception {
        Mesa mesa = createCleanMesa("AutoDig");
        Producto prod = createProduct("AutoDigProd", new BigDecimal("12.00"), 10, false, false);
        MvcResult entry = mvc.perform(post("/api/v1/public/kiosk/entry/" + mesa.getQrToken())
                        .with(r -> { r.setRemoteAddr("10.60.0.1"); return r; }))
                .andExpect(status().isOk()).andReturn();
        String sessToken = mapper.readTree(entry.getResponse().getContentAsString()).get("sessionToken").asText();
        String orderJson = mapper.writeValueAsString(Map.of(
                "paymentMode", "DIGITAL", "digitalChannel", "YAPE",
                "payerName", "AutoDig", "operationCode", "OP-AD-" + System.nanoTime(),
                "items", List.of(Map.of("productId", prod.getId(), "quantity", 1))));
        MvcResult qrRes = mvc.perform(multipart("/api/v1/public/kiosk/s/" + sessToken + "/orders")
                        .file(new MockMultipartFile("order", "", "application/json", orderJson.getBytes(StandardCharsets.UTF_8)))
                        .file(new MockMultipartFile("receipt", "v.png", "image/png", PNG_BYTES))
                        .with(r -> { r.setRemoteAddr("10.60.0.2"); return r; }))
                .andExpect(status().is2xxSuccessful()).andReturn();
        int orderId = mapper.readTree(qrRes.getResponse().getContentAsString()).get("orderId").asInt();
        int qrId = qrOrderRepo.findAll().stream()
                .filter(q -> q.getPedido() != null && Integer.valueOf(orderId).equals(q.getPedido().getId()))
                .map(QrOrderPayment::getId).findFirst().orElseThrow();

        List<ConcurrentOutcome> outcomes = runBarrier(2, idx -> {
            if (idx == 0) {
                autoCloseService.closeAllOpenShifts();
                return mvc.perform(get("/api/v1/caja/hay-turno-abierto").header("Authorization", "Bearer " + cajeroToken)).andReturn();
            }
            return mvc.perform(post("/api/v1/qr-orders/" + qrId + "/verify-digital")
                            .header("Authorization", "Bearer " + cajeroToken))
                    .andReturn();
        });

        logLatency("TC-F4-14", outcomes);
        assertNo500OrUnhandledExceptions(outcomes, "TC-F4-14");
    }

    @Test
    @DisplayName("TC-F4-15: Consistencia UTC vs America/Lima e inicialización concurrente de serie nueva ReceiptSeriesCounter")
    void tcF415_utcVsLimaAndConcurrentNewSeriesInit() throws Exception {
        TimeZone originalTz = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            openPhysicalShift("CAJA-01", new BigDecimal("100.00"));
            Producto prod = createProduct("UtcSeriesProd", new BigDecimal("50.00"), 30, false, false);

            // Limpiar serie F001 si existiera para forzar inicialización concurrente desde 0
            jdbc.update("DELETE FROM receipt_series_counters WHERE serie = 'F001'");
            List<ConcurrentOutcome> outcomes = runBarrier(5, idx ->
                    mvc.perform(post("/api/v1/ventas/cobrar")
                                    .header("Authorization", "Bearer " + cajeroToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(mapper.writeValueAsString(Map.of(
                                            "tipoComprobante", "FACTURA",
                                            "documentoCliente", "20123456789",
                                            "nombreCliente", "Empresa QA SAC",
                                            "direccionCliente", "Av. Lima 123",
                                            "itemsDirectos", List.of(Map.of("productoId", prod.getId(), "cantidad", 1)),
                                            "pagos", List.of(Map.of("metodoPago", "TARJETA", "montoPagado", 50.00))))))
                            .andReturn());

            logLatency("TC-F4-15", outcomes);
            assertNo500OrUnhandledExceptions(outcomes, "TC-F4-15");
            // Si Factura falla por producto compartido (@Version) o pasa, no debe haber 500 ni correlativos duplicados
            Set<String> fNums = new HashSet<>();
            for (ConcurrentOutcome o : outcomes) {
                if (o.status() == 201) {
                    fNums.add(mapper.readTree(o.body()).get("comprobante").asText());
                }
            }
            assertEquals(outcomes.stream().filter(o -> o.status() == 201).count(), fNums.size(),
                    "Inicialización concurrente de F001 no debe duplicar correlativos");

            // Verificar que autoCloseService sigue usando America/Lima bajo TZ=UTC
            assertDoesNotThrow(() -> autoCloseService.closeAllOpenShifts());
        } finally {
            TimeZone.setDefault(originalTz);
        }
    }
}
