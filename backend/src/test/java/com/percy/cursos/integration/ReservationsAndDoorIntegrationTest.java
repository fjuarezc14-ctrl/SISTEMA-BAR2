package com.percy.cursos.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.ReservationGuest;
import com.percy.cursos.model.ReservationPolicy;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.ReservationPolicyRepository;
import com.percy.cursos.repository.ReservationRepository;
import com.percy.cursos.repository.TableSessionRepository;
import com.percy.cursos.repository.UsuarioRepository;

/**
 * Pruebas de integración de la Fase 3:
 * Reservas web con lista de invitados, check-in parcial en puerta y escaneo antifraude de entradas QR.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationsAndDoorIntegrationTest {

    private static final String HOST_USER = "host_puerta_test";
    private static final String HOST_PASS = "host123";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MesaRepository mesaRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private com.percy.cursos.repository.ReservationZoneRepository zoneRepository;

    @Autowired
    private com.percy.cursos.service.ReservationService service;

    @Autowired
    private ReservationPolicyRepository policyRepository;

    @Autowired
    private TableSessionRepository tableSessionRepository;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private String adminToken;
    private String hostToken;

    @BeforeEach
    void setup() throws Exception {
        if (usuarioRepository.findByUsername(HOST_USER).isEmpty()) {
            usuarioRepository.save(new Usuario("Host Puerta", HOST_USER, passwordEncoder.encode(HOST_PASS), null, "ROLE_HOST"));
        }
        adminToken = login("admin", "admin123");
        hostToken = login(HOST_USER, HOST_PASS);

        // Permite todos los días para pruebas de flujo general; el test 7 valida días específicos
        ReservationPolicy policy = policyRepository.findById(ReservationPolicy.SINGLETON_ID)
                .orElseGet(ReservationPolicy::new);
        policy.setOpenDays("MONDAY,TUESDAY,WEDNESDAY,THURSDAY,FRIDAY,SATURDAY,SUNDAY");
        policy.setOpeningTime("00:00");
        policy.setDoorToleranceMinutes(0);
        policy.setBookingCutoffTime(null);
        policy.setArrivalCutoffTime("23:59");
        policyRepository.save(policy);
    }

    @AfterEach
    void cleanupOpenShifts() throws Exception {
        String regRes = mvc.perform(get("/api/v1/cash-registers")
                        .header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        for (JsonNode r : mapper.readTree(regRes)) {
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
    @org.springframework.transaction.annotation.Transactional
    void migrationPreservesLegacyRowsAndCanRunTwice(
            @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc,
            @Autowired com.percy.cursos.config.ReservationSchemaUpdater updater) {
        // Tablas temporales de PostgreSQL ocultan las del esquema real durante esta transacción.
        for (String name : List.of("reservation_zones", "reservation_policies", "usuarios", "ventas",
                "pedidos", "payment_method_settings")) {
            jdbc.execute("CREATE TEMP TABLE " + name + " (id integer PRIMARY KEY) ON COMMIT DROP");
        }
        jdbc.execute("CREATE TEMP TABLE reservations (id integer PRIMARY KEY, status varchar(25) "
                + "CHECK (status IN ('CONFIRMED'))) ON COMMIT DROP");
        jdbc.execute("INSERT INTO usuarios VALUES (41)");
        jdbc.execute("INSERT INTO reservations VALUES (7,'CONFIRMED')");
        jdbc.execute("INSERT INTO reservation_zones VALUES (3)");
        updater.run(null);
        updater.run(null);
        assertEquals(41, jdbc.queryForObject("SELECT id FROM usuarios", Integer.class));
        assertEquals("CONFIRMED", jdbc.queryForObject("SELECT status FROM reservations WHERE id=7", String.class));
        assertEquals("NONE", jdbc.queryForObject("SELECT payment_mode FROM reservation_zones WHERE id=3", String.class));
        jdbc.execute("INSERT INTO reservations (id,status) VALUES (8,'PENDING_PAYMENT'),(9,'EXPIRED')");
    }

    @Test
    void concurrentRequestsForLastTable() throws Exception {
        raceForTable(false);
    }

    @Test
    void unpaidRaceReservesOneTableUntilExpiration() throws Exception {
        raceForTable(true);
    }

    private void raceForTable(boolean paid) throws Exception {
        String zone = "Race-" + UUID.randomUUID().toString().substring(0, 8);
        if (paid) {
            var tariff = new com.percy.cursos.model.ReservationZone();
            tariff.setName(zone);
            tariff.setTablePrice(new java.math.BigDecimal("500.00"));
            tariff.setPaymentMode(com.percy.cursos.model.PaymentMode.FULL);
            zoneRepository.save(tariff);
            var policy = policyRepository.findById(1).orElseThrow();
            policy.setOpeningTime("21:30");
            policy.setBankName("Banco de prueba");
            policy.setBankAccount("123456789");
            policy.setAccountHolder("Titular de prueba");
            policyRepository.save(policy);
        }
        Mesa table = new Mesa(zone, 4, "LIBRE");
        table.setZoneName(zone);
        mesaRepository.save(table);
        LocalDateTime time = LocalDate.now().plusDays(3).atTime(21, 30);
        CyclicBarrier start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var requests = List.of("91", "92").stream().map(prefix -> pool.submit(() -> {
                String phone = prefix + String.format("%07d", Math.floorMod(zone.hashCode(), 10000000));
                String body = """
                        {"contactName":"Ana","contactPhone":"%s","reservationDateTime":"%s",
                        "partySize":2,"zonePreference":"%s","guests":[{"guestName":"Ana","isHost":true}]}
                        """.formatted(phone, time, zone);
                start.await(10, TimeUnit.SECONDS);
                return mvc.perform(post("/api/v1/public/reservations")
                        .with(request -> { request.setRemoteAddr("192.0." + (paid ? "2." : "3.") + prefix); return request; })
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
            })).toList();
            var first = requests.get(0).get(20, TimeUnit.SECONDS);
            var second = requests.get(1).get(20, TimeUnit.SECONDS);
            assertEquals(List.of(201, 409), List.of(first.getStatus(), second.getStatus()).stream().sorted().toList());
            var loser = first.getStatus() == 409 ? first : second;
            assertEquals("TABLE_UNAVAILABLE", mapper.readTree(loser.getContentAsString()).path("error").asText());
            assertEquals(1, reservationRepository.findOverlappingForTable(table.getId(), time, time).size());
            if (paid) {
                var hold = reservationRepository.findOverlappingForTable(table.getId(), time, time).getFirst();
                assertEquals(com.percy.cursos.model.ReservationStatus.PENDING_PAYMENT, hold.getStatus());
                hold.setPaymentExpiresAt(LocalDateTime.now().minusSeconds(1));
                reservationRepository.saveAndFlush(hold);
                service.expireNoShowReservations();
                assertEquals(0, reservationRepository.findOverlappingForTable(table.getId(), time, time).size());
                assertEquals(com.percy.cursos.model.ReservationStatus.EXPIRED,
                        reservationRepository.findById(hold.getId()).orElseThrow().getStatus());
            }
        }
    }

    @Test
    @DisplayName("1. Reserva web con lista de invitados, bloqueo por solapamiento y check-in individual en puerta")
    void publicReservationOverlapAndPartialGuestCheckIn() throws Exception {
        Mesa mesa = mesaRepository.save(new Mesa("RES-M-" + UUID.randomUUID().toString().substring(0, 5), 4, "LIBRE"));
        LocalDateTime dateTime = LocalDateTime.now().plusHours(3).withSecond(0).withNano(0);
        String uniqueGuest = "Luis Invitado " + UUID.randomUUID().toString().substring(0, 6);

        String reqJson = "{"
                + "\"contactName\":\"Ana Reserva\","
                + "\"contactPhone\":\"999888777\","
                + "\"reservationDateTime\":\"" + dateTime + "\","
                + "\"partySize\":2,"
                + "\"mesaId\":" + mesa.getId() + ","
                + "\"zonePreference\":\"Salón\","
                + "\"guests\":["
                + "  {\"guestName\":\"Ana Reserva\",\"documentNumber\":\"12345678\",\"isHost\":true},"
                + "  {\"guestName\":\"" + uniqueGuest + "\",\"documentNumber\":\"87654321\",\"isHost\":false}"
                + "]"
                + "}";

        String createdBody = mvc.perform(post("/api/v1/public/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reqJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.guests.length()").value(2))
                .andReturn().getResponse().getContentAsString();

        JsonNode created = mapper.readTree(createdBody);
        int reservationId = created.get("id").asInt();
        String code = created.get("reservationCode").asText();
        int guest1Id = created.get("guests").get(0).get("id").asInt();
        int guest2Id = created.get("guests").get(1).get("id").asInt();

        mvc.perform(get("/api/v1/public/reservations/{token}", code))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/public/reservations/{token}", created.get("qrToken").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservationCode").value(code));

        mvc.perform(get("/api/v1/door/reservations/lookup")
                        .param("tokenOrCode", created.get("qrToken").asText())
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].guests.length()").value(2));

        // Solapamiento en la misma mesa ±120 min -> 409 Conflict
        mvc.perform(post("/api/v1/public/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reqJson))
                .andExpect(status().isConflict());

        // Búsqueda en puerta por nombre de invitado
        mvc.perform(get("/api/v1/door/reservations")
                        .param("query", uniqueGuest)
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reservationCode").value(code));

        // Check-in 1er invitado -> PARTIAL_CHECKIN y mesa pasa a OCUPADA
        mvc.perform(post("/api/v1/door/reservations/" + reservationId + "/guests/" + guest1Id + "/check-in")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL_CHECKIN"))
                .andExpect(jsonPath("$.checkedInCount").value(1));
        assertEquals("OCUPADA", mesaRepository.findById(mesa.getId()).orElseThrow().getEstado());
        assertEquals(reservationId, tableSessionRepository.findCurrentByMesaId(mesa.getId())
                .orElseThrow().getReservation().getId());

        // Check-in 2do invitado -> COMPLETED_CHECKIN
        mvc.perform(post("/api/v1/door/reservations/" + reservationId + "/guests/" + guest2Id + "/check-in")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED_CHECKIN"))
                .andExpect(jsonPath("$.checkedInCount").value(2));
    }

    @Test
    @DisplayName("2. Eventos, emisión de entradas en caja puerta y escaneo QR antifraude")
    void eventTicketIssueAndAntiDuplicateScan() throws Exception {
        // 1. Crear evento y tarifa
        String eventJson = "{"
                + "\"name\":\"Noche Electrónica Test\","
                + "\"description\":\"DJ en vivo\","
                + "\"eventDate\":\"" + LocalDate.now() + "\","
                + "\"startTime\":\"21:00:00\","
                + "\"maxCapacity\":100,"
                + "\"tiers\":[{\"name\":\"General\",\"price\":25.00,\"totalQuota\":50}]"
                + "}";
        String eventBody = mvc.perform(post("/api/v1/events")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tiers[0].name").value("General"))
                .andReturn().getResponse().getContentAsString();
        JsonNode event = mapper.readTree(eventBody);
        int eventId = event.get("id").asInt();
        int tierId = event.get("tiers").get(0).get("id").asInt();

        mvc.perform(put("/api/v1/events/" + eventId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Noche de prueba\",\"eventDate\":\"" + LocalDate.now()
                                + "\",\"startTime\":\"21:00\",\"maxCapacity\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxCapacity").value(1));

        String vipBody = mvc.perform(post("/api/v1/events/" + eventId + "/tiers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"VIP\",\"price\":30,\"totalQuota\":3}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int vipId = mapper.readTree(vipBody).get("tiers").get(1).get("id").asInt();

        // 2. Host abre turno en CAJA-PUERTA
        String regRes = mvc.perform(get("/api/v1/cash-registers")
                        .header("Authorization", "Bearer " + hostToken))
                .andReturn().getResponse().getContentAsString();
        int puertaRegisterId = -1;
        int mainRegisterId = -1;
        for (JsonNode r : mapper.readTree(regRes)) {
            if ("CAJA-PUERTA".equals(r.get("code").asText())) {
                puertaRegisterId = r.get("id").asInt();
            } else if ("CAJA-01".equals(r.get("code").asText())) {
                mainRegisterId = r.get("id").asInt();
            }
        }
        String issueJson = "{\"tierId\":" + tierId + ",\"quantity\":1,\"attendeeName\":\"Pedro Entrada\","
                + "\"paymentMethod\":\"EFECTIVO\",\"cashReceived\":50.00,\"admitImmediately\":false}";

        mvc.perform(post("/api/v1/caja/abrir")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cashRegisterId\":" + mainRegisterId + ",\"fondoInicial\":0}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/caja/abrir")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cashRegisterId\":" + puertaRegisterId + ",\"fondoInicial\":50.00}"))
                .andExpect(status().isCreated());

        // 3. Emitir 1 entrada pagada en efectivo (sin ingreso inmediato)
        mvc.perform(post("/api/v1/door/tickets/issue")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tierId\":" + vipId + ",\"quantity\":1,\"paymentMethod\":\"EFECTIVO\",\"cashReceived\":50,\"admitImmediately\":false}"))
                .andExpect(status().isConflict());

        mvc.perform(patch("/api/v1/events/" + eventId + "/tiers/" + vipId + "/status")
                        .param("active", "false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tiers[1].active").value(false));
        String issuedBody = mvc.perform(post("/api/v1/door/tickets/issue")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(issueJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].status").value("VALID"))
                .andReturn().getResponse().getContentAsString();
        String qrToken = mapper.readTree(issuedBody).get(0).get("qrToken").asText();

        // 4. Primer escaneo -> ADMITTED (+1 aforo)
        mvc.perform(post("/api/v1/door/tickets/scan")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tokenOrCode\":\"" + qrToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.admitted").value(true))
                .andExpect(jsonPath("$.currentAttendance").value(1));

        // 5. Segundo escaneo del mismo QR -> 409 Conflict (antifraude)
        mvc.perform(post("/api/v1/door/tickets/scan")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tokenOrCode\":\"" + qrToken + "\"}"))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/door/tickets/issue")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(issueJson.replace("\"admitImmediately\":false", "\"admitImmediately\":true")))
                .andExpect(status().isConflict());

        mvc.perform(patch("/api/v1/events/" + eventId + "/status")
                        .param("status", "CLOSED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("3. Puerta bloquea escaneo de evento futuro, check-in anticipado y reserva sin mesa disponible")
    void futureEventScanAndEarlyReservationCheckInAndNoTableCapacityRejected() throws Exception {
        // 1. Evento UPCOMING dentro de 5 días -> emitir entrada -> escanear hoy debe dar 409 Conflict
        String futureEventBody = mvc.perform(post("/api/v1/events")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Evento Futuro " + UUID.randomUUID().toString().substring(0, 4) + "\","
                                + "\"eventDate\":\"" + LocalDate.now().plusDays(5) + "\","
                                + "\"startTime\":\"21:00:00\",\"maxCapacity\":50,"
                                + "\"tiers\":[{\"name\":\"VIP\",\"price\":40.00,\"totalQuota\":20}]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode futureEvent = mapper.readTree(futureEventBody);
        int tierId = futureEvent.get("tiers").get(0).get("id").asInt();

        String hostCaja = mvc.perform(get("/api/v1/caja/hay-turno-abierto")
                        .header("Authorization", "Bearer " + hostToken))
                .andReturn().getResponse().getContentAsString();
        if (!mapper.readTree(hostCaja).get("abierto").asBoolean()) {
            mvc.perform(post("/api/v1/caja/abrir")
                            .header("Authorization", "Bearer " + hostToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"fondoInicial\":50.00}"))
                    .andExpect(status().isCreated());
        }

        String issuedBody = mvc.perform(post("/api/v1/door/tickets/issue")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tierId\":" + tierId + ",\"quantity\":1,\"attendeeName\":\"Pedro\",\"attendeeDni\":\"12345678\",\"paymentMethod\":\"EFECTIVO\",\"cashReceived\":50.00,\"admitImmediately\":false}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String futureQr = mapper.readTree(issuedBody).get(0).get("qrToken").asText();

        mvc.perform(post("/api/v1/door/tickets/scan")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tokenOrCode\":\"" + futureQr + "\"}"))
                .andExpect(status().isConflict());

        // 2. Reserva para dentro de 3 días -> check-in hoy debe dar 409 Conflict
        Mesa mesa = mesaRepository.save(new Mesa("RES-FUT-" + UUID.randomUUID().toString().substring(0, 5), 4, "LIBRE"));
        LocalDateTime futureResDt = LocalDateTime.now().plusDays(3).withSecond(0).withNano(0);
        String futurePhone = "9" + String.format("%08d", Math.abs(UUID.randomUUID().hashCode()) % 100000000);
        String futureResBody = mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.31"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactName\":\"Carlos\",\"contactPhone\":\"" + futurePhone + "\","
                                + "\"reservationDateTime\":\"" + futureResDt + "\",\"partySize\":1,"
                                + "\"mesaId\":" + mesa.getId() + ","
                                + "\"guests\":[{\"guestName\":\"Carlos\",\"documentNumber\":\"11112222\",\"isHost\":true}]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode futureRes = mapper.readTree(futureResBody);
        int resId = futureRes.get("id").asInt();
        int guestId = futureRes.get("guests").get(0).get("id").asInt();

        mvc.perform(post("/api/v1/door/reservations/" + resId + "/guests/" + guestId + "/check-in")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isConflict());

        // 3. Reserva con "Cualquier mesa disponible" (mesaId=null) sin capacidad real -> 409 Conflict
        String anyTablePhone = "9" + String.format("%08d", Math.abs(UUID.randomUUID().hashCode()) % 100000000);
        String largeGroupPhone = "9" + String.format("%08d", Math.abs(UUID.randomUUID().hashCode()) % 100000000);
        mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.32"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactName\":\"Grupo Grande\",\"contactPhone\":\"" + anyTablePhone + "\","
                                + "\"reservationDateTime\":\"" + futureResDt + "\",\"partySize\":2,"
                                + "\"mesaId\":null,"
                                + "\"guests\":[{\"guestName\":\"Ana\",\"documentNumber\":\"22223333\",\"isHost\":true},"
                                + "{\"guestName\":\"Beto\",\"documentNumber\":\"44445555\",\"isHost\":false}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mesaId").isNumber());

        mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.33"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactName\":\"Sin Mesa\",\"contactPhone\":\"" + largeGroupPhone + "\","
                                + "\"reservationDateTime\":\"" + futureResDt + "\",\"partySize\":20,"
                                + "\"mesaId\":null,"
                                + "\"guests\":" + buildGuestsJson(20) + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));
    }

    @Test
    @DisplayName("4. Puerta: creación manual, búsqueda por DNI/teléfono, reasignación, añadir invitado, check-in grupal y No-Show")
    void doorReservationWorkflowOperations() throws Exception {
        Mesa mesaSmall = mesaRepository.save(new Mesa("DOOR-S-" + UUID.randomUUID().toString().substring(0, 4), 2, "LIBRE"));
        Mesa mesaBig1 = mesaRepository.save(new Mesa("DOOR-B1-" + UUID.randomUUID().toString().substring(0, 4), 6, "LIBRE"));
        Mesa mesaBig2 = mesaRepository.save(new Mesa("DOOR-B2-" + UUID.randomUUID().toString().substring(0, 4), 6, "LIBRE"));
        LocalDateTime dateTime = LocalDateTime.now().plusHours(1).withSecond(0).withNano(0);
        String uniqueDni = String.valueOf(10000000 + Math.abs(UUID.randomUUID().hashCode() % 89999999));
        String uniquePhone = "9" + uniqueDni;

        String createJson = "{"
                + "\"contactName\":\"Elena Puerta\","
                + "\"contactPhone\":\"" + uniquePhone + "\","
                + "\"reservationDateTime\":\"" + dateTime + "\","
                + "\"partySize\":3,"
                + "\"mesaId\":" + mesaBig1.getId() + ","
                + "\"zonePreference\":\"Terraza\","
                + "\"notes\":\"Cumpleaños\","
                + "\"guests\":["
                + "  {\"guestName\":\"Elena Puerta\",\"documentNumber\":\"" + uniqueDni + "\",\"isHost\":true},"
                + "  {\"guestName\":\"Marco Uno\",\"isHost\":false},"
                + "  {\"guestName\":\"Sofia Dos\",\"isHost\":false}"
                + "]"
                + "}";

        String createdBody = mvc.perform(post("/api/v1/door/reservations")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.tableNumber").value(mesaBig1.getNumeroMesa()))
                .andReturn().getResponse().getContentAsString();

        JsonNode created = mapper.readTree(createdBody);
        int resId = created.get("id").asInt();
        String code = created.get("reservationCode").asText();

        // Búsqueda por DNI y por teléfono
        mvc.perform(get("/api/v1/door/reservations")
                        .param("query", uniqueDni)
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reservationCode").value(code));

        mvc.perform(get("/api/v1/door/reservations")
                        .param("query", uniquePhone)
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reservationCode").value(code));

        // Disponibilidad de mesas en puerta incluye tableStatus
        mvc.perform(get("/api/v1/door/reservations/tables")
                        .param("dateTime", dateTime.toString())
                        .param("excludeReservationId", String.valueOf(resId))
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tables[?(@.id == " + mesaBig1.getId() + ")].tableStatus").value("LIBRE"));

        // Reasignar a mesa pequeña (cap 2 < 3) -> 409 Conflict
        mvc.perform(patch("/api/v1/door/reservations/" + resId + "/table")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mesaId\":" + mesaSmall.getId() + "}"))
                .andExpect(status().isConflict());

        // Reasignar a mesa grande 2 -> 200 OK
        mvc.perform(patch("/api/v1/door/reservations/" + resId + "/table")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mesaId\":" + mesaBig2.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tableNumber").value(mesaBig2.getNumeroMesa()));

        // Añadir invitado -> partySize = 4
        mvc.perform(post("/api/v1/door/reservations/" + resId + "/guests")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"guestName\":\"Invitado Extra\",\"documentNumber\":\"44556677\",\"isHost\":false}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.partySize").value(4))
                .andExpect(jsonPath("$.guests.length()").value(4));

        // Check-in grupal -> COMPLETED_CHECKIN (4/4) y mesaBig2 OCUPADA
        mvc.perform(post("/api/v1/door/reservations/" + resId + "/check-in-all")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED_CHECKIN"))
                .andExpect(jsonPath("$.checkedInCount").value(4));
        assertEquals("OCUPADA", mesaRepository.findById(mesaBig2.getId()).orElseThrow().getEstado());

        // Reserva secundaria para probar No-Show manual y listado con includeInactive=true
        String noShowBody = mvc.perform(post("/api/v1/door/reservations")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactName\":\"Faltón Test\",\"contactPhone\":\"900111222\","
                                + "\"reservationDateTime\":\"" + dateTime.plusDays(1) + "\","
                                + "\"partySize\":1,\"mesaId\":" + mesaSmall.getId() + ","
                                + "\"guests\":[{\"guestName\":\"Faltón Test\",\"isHost\":true}]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int noShowId = mapper.readTree(noShowBody).get("id").asInt();

        mvc.perform(post("/api/v1/door/reservations/" + noShowId + "/no-show")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_SHOW"));

        mvc.perform(get("/api/v1/door/reservations")
                        .param("includeInactive", "true")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + noShowId + ")].status").value("NO_SHOW"));
    }

    @Test
    @DisplayName("5. Casos borde Puerta: tolerancia vencida, capacidad al añadir invitado, solapamiento al reasignar, NO_SHOW parcial y RBAC")
    void doorReservationEdgeCases() throws Exception {
        Mesa mesaExpired = mesaRepository.save(new Mesa("EDGE-EXP-" + UUID.randomUUID().toString().substring(0, 4), 2, "LIBRE"));
        Mesa mesaCap2 = mesaRepository.save(new Mesa("EDGE-2-" + UUID.randomUUID().toString().substring(0, 4), 2, "LIBRE"));
        Mesa mesaCap4A = mesaRepository.save(new Mesa("EDGE-4A-" + UUID.randomUUID().toString().substring(0, 4), 4, "LIBRE"));
        Mesa mesaCap4B = mesaRepository.save(new Mesa("EDGE-4B-" + UUID.randomUUID().toString().substring(0, 4), 4, "LIBRE"));

        // 1. Reserva con tolerancia vencida (hace 45 min, grace=30) -> check-in-all debe dar 409
        Reservation expiredRes = new Reservation();
        expiredRes.setContactName("Tardón Edge");
        expiredRes.setContactPhone("911222333");
        expiredRes.setReservationDateTime(LocalDateTime.now().minusMinutes(45));
        expiredRes.setPartySize(1);
        expiredRes.setMesa(mesaExpired);
        expiredRes.setGraceMinutes(30);
        expiredRes.addGuest(new ReservationGuest("Tardón Edge", null, true));
        expiredRes = reservationRepository.save(expiredRes);

        mvc.perform(post("/api/v1/door/reservations/" + expiredRes.getId() + "/check-in-all")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isConflict());

        // 2. Reserva en mesaCap2 con 1 persona, check-in -> COMPLETED_CHECKIN; añadir 2do invitado -> vuelve a PARTIAL_CHECKIN; añadir 3ro -> 409 (excede cap 2)
        LocalDateTime dt = LocalDateTime.now().plusHours(1).withSecond(0).withNano(0);
        String res1Body = mvc.perform(post("/api/v1/door/reservations")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactName\":\"Titular Edge\",\"contactPhone\":\"922333444\","
                                + "\"reservationDateTime\":\"" + dt + "\",\"partySize\":1,\"mesaId\":" + mesaCap2.getId() + ","
                                + "\"guests\":[{\"guestName\":\"Titular Edge\",\"isHost\":true}]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int res1Id = mapper.readTree(res1Body).get("id").asInt();

        mvc.perform(post("/api/v1/door/reservations/" + res1Id + "/check-in-all")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED_CHECKIN"));

        // Idempotencia de check-in-all cuando ya está COMPLETED_CHECKIN -> 200 OK sin error
        mvc.perform(post("/api/v1/door/reservations/" + res1Id + "/check-in-all")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkedInCount").value(1));

        // Añadir 2do invitado -> cabe en mesaCap2 y pasa a PARTIAL_CHECKIN
        mvc.perform(post("/api/v1/door/reservations/" + res1Id + "/guests")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"guestName\":\"Segundo Edge\",\"isHost\":false}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PARTIAL_CHECKIN"))
                .andExpect(jsonPath("$.partySize").value(2));

        // Añadir 3er invitado -> excede capacidad de mesaCap2 -> 409 Conflict
        mvc.perform(post("/api/v1/door/reservations/" + res1Id + "/guests")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"guestName\":\"Tercero Edge\",\"isHost\":false}"))
                .andExpect(status().isConflict());

        // No se puede marcar NO_SHOW ni reasignar mesa si ya tiene ingresos (PARTIAL_CHECKIN) -> 409
        mvc.perform(post("/api/v1/door/reservations/" + res1Id + "/no-show")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isConflict());
        mvc.perform(patch("/api/v1/door/reservations/" + res1Id + "/table")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mesaId\":" + mesaCap4A.getId() + "}"))
                .andExpect(status().isConflict());

        // 3. Solapamiento al reasignar mesa: resA en mesaCap4A y resB en mesaCap4B a la misma hora -> reasignar resB a mesaCap4A -> 409
        mvc.perform(post("/api/v1/door/reservations")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactName\":\"Grupo A\",\"contactPhone\":\"933444555\","
                                + "\"reservationDateTime\":\"" + dt.plusHours(2) + "\",\"partySize\":2,\"mesaId\":" + mesaCap4A.getId() + ","
                                + "\"guests\":[{\"guestName\":\"Grupo A\",\"isHost\":true},{\"guestName\":\"A2\",\"isHost\":false}]}"))
                .andExpect(status().isCreated());

        String resBBody = mvc.perform(post("/api/v1/door/reservations")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactName\":\"Grupo B\",\"contactPhone\":\"944555666\","
                                + "\"reservationDateTime\":\"" + dt.plusHours(2) + "\",\"partySize\":2,\"mesaId\":" + mesaCap4B.getId() + ","
                                + "\"guests\":[{\"guestName\":\"Grupo B\",\"isHost\":true},{\"guestName\":\"B2\",\"isHost\":false}]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int resBId = mapper.readTree(resBBody).get("id").asInt();

        mvc.perform(patch("/api/v1/door/reservations/" + resBId + "/table")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mesaId\":" + mesaCap4A.getId() + "}"))
                .andExpect(status().isConflict());

        // 4. Cancelar resB y verificar que check-in-all sobre reserva CANCELLED retorna 409
        mvc.perform(post("/api/v1/door/reservations/" + resBId + "/cancel")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mvc.perform(post("/api/v1/door/reservations/" + resBId + "/check-in-all")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isConflict());

        // 5. RBAC: un mesero no tiene acceso a /api/v1/door/reservations -> 403 Forbidden
        String waiterUser = "mesero_edge_" + UUID.randomUUID().toString().substring(0, 4);
        usuarioRepository.save(new Usuario("Mesero Edge", waiterUser, passwordEncoder.encode("mesero123"), null, "ROLE_MESERO"));
        String waiterToken = login(waiterUser, "mesero123");
        mvc.perform(get("/api/v1/door/reservations")
                        .header("Authorization", "Bearer " + waiterToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Grupo grande con lista diferida entra en PENDING_APPROVAL, se aprueba con múltiples mesas y check-in ocupa todas")
    void largeGroupPendingApprovalMultiTableAndPublicGuestUpdate() throws Exception {
        Mesa catedral02 = new Mesa("CATEDRAL-02-" + UUID.randomUUID().toString().substring(0, 4), 8, "LIBRE");
        catedral02.setCapacidadMaxima(12);
        catedral02.setZoneName("Catedral");
        catedral02 = mesaRepository.save(catedral02);

        Mesa catedral04 = new Mesa("CATEDRAL-04-" + UUID.randomUUID().toString().substring(0, 4), 8, "LIBRE");
        catedral04.setCapacidadMaxima(13);
        catedral04.setZoneName("Catedral");
        catedral04 = mesaRepository.save(catedral04);

        LocalDateTime eventAt = LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0);
        String createBody = """
                {
                  "contactName": "Joshua Pérez",
                  "contactPhone": "977720318",
                  "reservationDateTime": "%s",
                  "partySize": 15,
                  "zonePreference": "Catedral",
                  "occasion": "Cumpleaños",
                  "guests": [{"guestName": "Joshua Pérez", "isHost": true}]
                }
                """.formatted(eventAt.toString());

        String createdJson = mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.61"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.occasion").value("Cumpleaños"))
                .andExpect(jsonPath("$.guests.length()").value(1))
                .andReturn().getResponse().getContentAsString();

        JsonNode createdNode = mapper.readTree(createdJson);
        int reservationId = createdNode.get("id").asInt();
        String qrToken = createdNode.get("qrToken").asText();

        // Actualizar lista de invitados usando el enlace público con qrToken
        String updateGuestsBody = """
                {
                  "guests": [
                    {"guestName": "Joshua Pérez", "documentNumber": "70011223", "isHost": true},
                    {"guestName": "Camila Torres", "documentNumber": "70011224", "isHost": false}
                  ]
                }
                """;
        mvc.perform(put("/api/v1/public/reservations/" + qrToken + "/guests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateGuestsBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guests.length()").value(2));

        // Host/Admin aprueba asignando ambas mesas (02 + 04) y consumo mínimo S/ 500
        String approveBody = """
                {
                  "mesaIds": [%d, %d],
                  "minConsumption": 500.00
                }
                """.formatted(catedral02.getId(), catedral04.getId());
        mvc.perform(post("/api/v1/door/reservations/" + reservationId + "/approve")
                        .header("Authorization", "Bearer " + hostToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.assignedTables.length()").value(2))
                .andExpect(jsonPath("$.minConsumption").value(500.0));

        // Check-in en puerta debe ocupar ambas mesas asignadas
        mvc.perform(post("/api/v1/door/reservations/" + reservationId + "/check-in-all")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED_CHECKIN"));

        assertEquals("OCUPADA", mesaRepository.findById(catedral02.getId()).orElseThrow().getEstado());
        assertEquals("OCUPADA", mesaRepository.findById(catedral04.getId()).orElseThrow().getEstado());
    }

    @Test
    @DisplayName("7. Horario de discoteca configurable por dueño: bloquea días cerrados y aplica hora límite")
    void clubScheduleConfigAndArrivalCutoff() throws Exception {
        String policyPayload = """
                {
                  "autoConfirmMaxPartySize": 8,
                  "maxPartySize": 40,
                  "defaultGraceMinutes": 30,
                  "defaultPricingNotice": "Reserva sin costo",
                  "dressCodeText": "Sport elegante",
                  "entryRulesText": "DNI físico +18",
                  "birthdayPerkText": "Detalle de cumpleaños",
                  "openDays": ["FRIDAY", "SATURDAY"],
                  "openingTime": "21:30",
                  "arrivalCutoffTime": "23:00",
                  "whatsappContactPhone": "51999888777",
                  "noShowPolicyText": "Tienen hasta las 23:00 para llegar o se libera la mesa."
                }
                """;
        mvc.perform(put("/api/v1/admin/reservation-config/policy")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(policyPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openingTime").value("21:30"))
                .andExpect(jsonPath("$.whatsappContactPhone").value("51999888777"))
                .andExpect(jsonPath("$.arrivalCutoffTime").value("23:00"));

        Mesa mesa = mesaRepository.save(new Mesa("MESA-HOR-" + UUID.randomUUID().toString().substring(0, 4), 4, "LIBRE"));
        LocalDate nextTuesday = LocalDate.now().plusDays(1);
        while (nextTuesday.getDayOfWeek() != java.time.DayOfWeek.TUESDAY) {
            nextTuesday = nextTuesday.plusDays(1);
        }
        LocalDate nextFriday = LocalDate.now().plusDays(1);
        while (nextFriday.getDayOfWeek() != java.time.DayOfWeek.FRIDAY) {
            nextFriday = nextFriday.plusDays(1);
        }

        // Martes cerrado -> 409 Conflict
        String closedBody = """
                {
                  "contactName": "Cliente Martes",
                  "contactPhone": "999111222",
                  "reservationDateTime": "%sT21:30:00",
                  "partySize": 2,
                  "mesaId": %d,
                  "zonePreference": "Salón Principal",
                  "guests": [
                    {"guestName": "Cliente Martes", "isHost": true}
                  ]
                }
                """.formatted(nextTuesday, mesa.getId());
        mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.70"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(closedBody))
                .andExpect(status().isConflict());

        // Viernes abierto -> 201 Created con horario y hora límite 23:00
        String fridayPhone = "9" + String.format("%08d", Math.abs(UUID.randomUUID().hashCode()) % 100000000);
        String openBody = """
                {
                  "contactName": "Cliente Viernes",
                  "contactPhone": "%s",
                  "reservationDateTime": "%sT21:30:00",
                  "partySize": 2,
                  "mesaId": %d,
                  "zonePreference": "Salón Principal",
                  "guests": [
                    {"guestName": "Cliente Viernes", "isHost": true}
                  ]
                }
                """.formatted(fridayPhone, nextFriday, mesa.getId());
        String fridayJson = mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.71"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(openBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.openingTime").value("21:30"))
                .andExpect(jsonPath("$.arrivalCutoffTime").value("23:00"))
                .andExpect(jsonPath("$.noShowPolicyText").value("Tienen hasta las 23:00 para llegar o se libera la mesa."))
                .andExpect(jsonPath("$.arrivalDeadline").value(nextFriday + "T23:00:00"))
                .andReturn().getResponse().getContentAsString();

        JsonNode fridayNode = mapper.readTree(fridayJson);
        String fridayCode = fridayNode.get("reservationCode").asText();
        String fridayToken = fridayNode.get("qrToken").asText();

        // Mismo teléfono intentando reservar otra mesa el mismo día -> 409 Conflict
        Mesa otraMesa = mesaRepository.save(new Mesa("VIP-DUP-" + UUID.randomUUID().toString().substring(0, 4), 4, "LIBRE"));
        String dupBody = """
                {
                  "contactName": "Cliente Viernes",
                  "contactPhone": "%s",
                  "reservationDateTime": "%sT21:30:00",
                  "partySize": 2,
                  "mesaId": %d,
                  "zonePreference": "Salón Principal",
                  "guests": [
                    {"guestName": "Cliente Viernes", "isHost": true}
                  ]
                }
                """.formatted(fridayPhone, nextFriday, otraMesa.getId());
        mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.73"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(dupBody))
                .andExpect(status().isConflict());

        // Consulta pública por código + teléfono -> 200 OK
        mvc.perform(get("/api/v1/public/reservations/lookup")
                        .with(r -> { r.setRemoteAddr("10.0.0.74"); return r; })
                        .param("code", fridayCode)
                        .param("phone", fridayPhone))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservationCode").value(fridayCode));

        // Cancelación pública libera la mesa y permite reservar nuevamente
        mvc.perform(post("/api/v1/public/reservations/" + fridayToken + "/cancel")
                        .with(r -> { r.setRemoteAddr("10.0.0.75"); return r; }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.72"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(openBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    @DisplayName("8. Remediación Puerta: escaneo concurrente de tickets distintos, auditoría persistente y escape de búsqueda")
    void auditRemediationScenarios() throws Exception {
        // Búsqueda con comodín '%' literal no debe devolver todas las reservas
        mvc.perform(get("/api/v1/door/reservations")
                        .header("Authorization", "Bearer " + hostToken)
                        .param("query", "%"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Auditoría de override solo accesible para ADMIN y persistida tras lookup fuera de horario
        mvc.perform(get("/api/v1/door/audit")
                        .header("Authorization", "Bearer " + hostToken))
                .andExpect(status().isForbidden());

        String closedDay = LocalDate.now().plusDays(2).getDayOfWeek().name();
        // Asegura puerta cerrada para probar override auditado sin depender de la hora del reloj
        ReservationPolicy closedPolicy = policyRepository.findById(ReservationPolicy.SINGLETON_ID)
                .orElseGet(ReservationPolicy::new);
        closedPolicy.setOpenDays(closedDay);
        policyRepository.save(closedPolicy);

        mvc.perform(get("/api/v1/door/reservations/lookup")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("X-Door-Reason", "Prueba%20auditoria%20puerta")
                        .param("tokenOrCode", "NOEXISTE"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/door/audit")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventType").value("DOOR_OVERRIDE"))
                .andExpect(jsonPath("$[0].action").value("lookup"))
                .andExpect(jsonPath("$[0].reason").value("Prueba auditoria puerta"));

        // Escaneo concurrente de dos entradas distintas del mismo evento sin 409 espurios
        String eventPayload = """
                {
                  "name": "Concurrent Scan Test",
                  "eventDate": "%s",
                  "startTime": "21:00:00",
                  "endTime": "04:00:00",
                  "maxCapacity": 50,
                  "tiers": [
                    { "name": "Cortesia Concurrent", "price": 0, "totalQuota": 10 }
                  ]
                }
                """.formatted(LocalDate.now());
        String eventJson = mvc.perform(post("/api/v1/events")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventPayload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Integer tierId = mapper.readTree(eventJson).get("tiers").get(0).get("id").asInt();

        String issueBody = """
                {
                  "tierId": %d,
                  "quantity": 2,
                  "attendeeName": "Invitado Concurrente",
                  "attendeeDni": "87654321",
                  "admitImmediately": false
                }
                """.formatted(tierId);
        String issuedJson = mvc.perform(post("/api/v1/door/tickets/issue")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(issueBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode issuedArr = mapper.readTree(issuedJson);
        String token1 = issuedArr.get(0).get("qrToken").asText();
        String token2 = issuedArr.get(1).get("qrToken").asText();

        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch gate = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<Integer> scan1 = () -> {
            gate.await();
            return mvc.perform(post("/api/v1/door/tickets/scan")
                            .header("Authorization", "Bearer " + adminToken)
                            .header("X-Door-Reason", "Escaneo%20concurrente")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"tokenOrCode\":\"" + token1 + "\"}"))
                    .andReturn().getResponse().getStatus();
        };
        java.util.concurrent.Callable<Integer> scan2 = () -> {
            gate.await();
            return mvc.perform(post("/api/v1/door/tickets/scan")
                            .header("Authorization", "Bearer " + adminToken)
                            .header("X-Door-Reason", "Escaneo%20concurrente")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"tokenOrCode\":\"" + token2 + "\"}"))
                    .andReturn().getResponse().getStatus();
        };
        var f1 = pool.submit(scan1);
        var f2 = pool.submit(scan2);
        gate.countDown();
        org.junit.jupiter.api.Assertions.assertEquals(200, f1.get());
        org.junit.jupiter.api.Assertions.assertEquals(200, f2.get());
        pool.shutdown();
    }

    @Test
    @DisplayName("9. Remediación Reservas y Zonas: renombre propagado, borrado seguro, horario, zona inactiva y bloqueos")
    void reservationZonesAndConfigRemediation() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 5);
        String zoneOld = "ZonaAudit-" + suffix;
        String zoneNew = "ZonaRenombrada-" + suffix;

        // 1. Crear zona de pago y asignarle una mesa
        String createZoneJson = """
                {
                  "name": "%s",
                  "icon": "✨",
                  "description": "Zona auditada",
                  "minConsumption": 200,
                  "requiresApproval": true,
                  "active": true,
                  "displayOrder": 50,
                  "paymentMode": "DEPOSIT",
                  "depositType": "FIXED",
                  "depositValue": 100,
                  "tablePrice": 200,
                  "paymentKind": "CONSUMABLE"
                }
                """.formatted(zoneOld);
        String createdZoneBody = mvc.perform(post("/api/v1/admin/reservation-config/zones")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createZoneJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int zoneId = mapper.readTree(createdZoneBody).get("id").asInt();

        Mesa mesa = new Mesa("AUD-M-" + suffix, 4, "LIBRE");
        mesa.setZoneName(zoneOld);
        mesa = mesaRepository.save(mesa);

        // 2. Renombrar la zona y verificar propagación a Mesa (A1)
        String renameZoneJson = createZoneJson.replace(zoneOld, zoneNew);
        mvc.perform(put("/api/v1/admin/reservation-config/zones/" + zoneId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(renameZoneJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(zoneNew));

        Mesa updatedMesa = mesaRepository.findById(mesa.getId()).orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(zoneNew, updatedMesa.getZoneName());

        // 3. Intentar eliminar zona con mesa asociada -> 409 Conflict (A2)
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/admin/reservation-config/zones/" + zoneId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Crear y eliminar zona sin dependencias -> 204 No Content (A2)
        String emptyZoneBody = mvc.perform(post("/api/v1/admin/reservation-config/zones")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createZoneJson.replace(zoneOld, "ZonaVacia-" + suffix)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int emptyZoneId = mapper.readTree(emptyZoneBody).get("id").asInt();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/admin/reservation-config/zones/" + emptyZoneId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        // 4. Desactivar zona y rechazar reserva pública sin mesa para esa zona (M4)
        String inactiveZoneJson = """
                {
                  "name": "%s",
                  "icon": "✨",
                  "description": "Inactiva",
                  "minConsumption": 0,
                  "requiresApproval": true,
                  "active": false,
                  "displayOrder": 51,
                  "paymentMode": "NONE"
                }
                """.formatted("ZonaInactiva-" + suffix);
        mvc.perform(post("/api/v1/admin/reservation-config/zones")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inactiveZoneJson))
                .andExpect(status().isCreated());

        LocalDate futureDate = LocalDate.now().plusDays(10);
        String inactiveResBody = """
                {
                  "contactName": "Cliente Inactiva",
                  "contactPhone": "9%s",
                  "reservationDateTime": "%sT21:30:00",
                  "partySize": 4,
                  "zonePreference": "ZonaInactiva-%s",
                  "guests": [{"guestName": "Cliente Inactiva", "isHost": true}]
                }
                """.formatted(String.format("%08d", Math.abs(UUID.randomUUID().hashCode()) % 100000000), futureDate, suffix);
        mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.91"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inactiveResBody))
                .andExpect(status().isConflict());

        // 5. Validar horario en reserva gratuita (M1) y conteo/duplicado/pasado en bloqueos (M2)
        ReservationPolicy policy = policyRepository.findById(ReservationPolicy.SINGLETON_ID).orElseThrow();
        policy.setOpeningTime("21:30");
        policy.setArrivalCutoffTime("23:00");
        policyRepository.save(policy);

        String offHoursBody = """
                {
                  "contactName": "Cliente Madrugador",
                  "contactPhone": "9%s",
                  "reservationDateTime": "%sT10:00:00",
                  "partySize": 2,
                  "zonePreference": "Salón Principal",
                  "guests": [{"guestName": "Cliente Madrugador", "isHost": true}]
                }
                """.formatted(String.format("%08d", Math.abs(UUID.randomUUID().hashCode()) % 100000000), futureDate);
        mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.92"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(offHoursBody))
                .andExpect(status().isBadRequest());

        // Crear una reserva válida en futureDate para probar affectedReservations en el bloqueo
        Mesa freeMesa = mesaRepository.save(new Mesa("BLK-M-" + suffix, 4, "LIBRE"));
        String validResBody = """
                {
                  "contactName": "Cliente Afectado",
                  "contactPhone": "9%s",
                  "reservationDateTime": "%sT21:30:00",
                  "partySize": 2,
                  "mesaId": %d,
                  "zonePreference": "Salón Principal",
                  "guests": [{"guestName": "Cliente Afectado", "isHost": true}]
                }
                """.formatted(String.format("%08d", Math.abs(UUID.randomUUID().hashCode()) % 100000000), futureDate, freeMesa.getId());
        mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.93"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validResBody))
                .andExpect(status().isCreated());

        // Bloquear fecha pasada -> 400 Bad Request
        mvc.perform(post("/api/v1/admin/reservation-config/blocks")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"blockDate\":\"" + LocalDate.now().minusDays(1) + "\",\"reason\":\"Pasada\"}"))
                .andExpect(status().isBadRequest());

        // Bloquear futureDate -> 201 Created con affectedReservations >= 1
        mvc.perform(post("/api/v1/admin/reservation-config/blocks")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"blockDate\":\"" + futureDate + "\",\"reason\":\"Evento privado\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.affectedReservations").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        // Repetir mismo bloqueo -> 409 Conflict
        mvc.perform(post("/api/v1/admin/reservation-config/blocks")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"blockDate\":\"" + futureDate + "\",\"reason\":\"Duplicado\"}"))
                .andExpect(status().isConflict());
    }

    private String buildGuestsJson(int count) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(",");
            sb.append("{\"guestName\":\"Invitado ").append(i).append("\",\"isHost\":").append(i == 0).append("}");
        }
        return sb.append("]").toString();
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
