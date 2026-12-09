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
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.MesaRepository;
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
        String futureResBody = mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.31"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactName\":\"Carlos\",\"contactPhone\":\"999111222\","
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
        mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.32"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactName\":\"Grupo Grande\",\"contactPhone\":\"999333444\","
                                + "\"reservationDateTime\":\"" + futureResDt + "\",\"partySize\":2,"
                                + "\"mesaId\":null,"
                                + "\"guests\":[{\"guestName\":\"Ana\",\"documentNumber\":\"22223333\",\"isHost\":true},"
                                + "{\"guestName\":\"Beto\",\"documentNumber\":\"44445555\",\"isHost\":false}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mesaId").isNumber());

        mvc.perform(post("/api/v1/public/reservations")
                        .with(r -> { r.setRemoteAddr("10.0.0.33"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactName\":\"Sin Mesa\",\"contactPhone\":\"999333555\","
                                + "\"reservationDateTime\":\"" + futureResDt + "\",\"partySize\":20,"
                                + "\"mesaId\":null,"
                                + "\"guests\":" + buildGuestsJson(20) + "}"))
                .andExpect(status().isConflict());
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
