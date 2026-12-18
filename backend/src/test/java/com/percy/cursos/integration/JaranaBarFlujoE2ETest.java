package com.percy.cursos.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Pruebas de integración E2E completas para JaranaBar:
 * Cubre autenticación, PIN con Rate Limiting, Carta, Mesas, Comandas, KDS, Caja, Venta y Arqueo Ciego.
 */
@SpringBootTest
@AutoConfigureMockMvc
class JaranaBarFlujoE2ETest {

    @Autowired
    private MockMvc mvc;

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    // Helper: Extrae token JWT tras login con usuario y contraseña
    private String login(String user, String pass) throws Exception {
        String res = mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + user + "\",\"password\":\"" + pass + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").exists())
                .andReturn().getResponse().getContentAsString();
        JsonNode node = mapper.readTree(res);
        return node.get("token").asText();
    }

    // Helper: Extrae token JWT tras login táctil con PIN
    private String pinLogin(String pin) throws Exception {
        String res = mvc.perform(post("/api/auth/pin-login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pin\":\"" + pin + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").exists())
                .andReturn().getResponse().getContentAsString();
        JsonNode node = mapper.readTree(res);
        return node.get("token").asText();
    }

    // Helper: true si hay cuentas sin cobrar (la BD de pruebas se conserva entre ejecuciones y el orden de los tests no es fijo)
    private boolean hayCuentasPendientes(String token) throws Exception {
        String res = mvc.perform(get("/api/v1/caja/resumen-pendientes")
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode n = mapper.readTree(res);
        return n.get("mesasAbiertas").asInt() > 0 || n.get("ventasRapidasPendientes").asInt() > 0;
    }

    // Helper: abre turno de caja solo si no hay uno abierto
    private void asegurarTurnoAbierto(String tokenCajero) throws Exception {
        String estadoCaja = mvc.perform(get("/api/v1/caja/hay-turno-abierto")
                .header("Authorization", "Bearer " + tokenCajero))
                .andReturn().getResponse().getContentAsString();
        if (!mapper.readTree(estadoCaja).get("abierto").asBoolean()) {
            mvc.perform(post("/api/v1/caja/abrir")
                    .header("Authorization", "Bearer " + tokenCajero)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"fondoInicial\":50.00}"))
                    .andExpect(status().isCreated());
        }
    }

    // Helper: busca una categoría por nombre en la carta pública
    private JsonNode categoriaPorNombre(String... nombres) throws Exception {
        String res = mvc.perform(get("/api/v1/categorias"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode categorias = mapper.readTree(res);
        for (String nombre : nombres) {
            for (JsonNode c : categorias) {
                if (nombre.equals(c.get("nombre").asText())) return c;
            }
        }
        throw new AssertionError("No existe ninguna de estas categorías: " + String.join(", ", nombres));
    }

    // Helper: crea un producto de prueba con stock propio (no depende del stock sembrado)
    private int crearProducto(String tokenAdmin, int categoriaId, String nombre, String precio) throws Exception {
        String res = mvc.perform(post("/api/v1/productos")
                .header("Authorization", "Bearer " + tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"categoriaId\":" + categoriaId + ",\"nombre\":\"" + nombre + "\",\"precioVenta\":" + precio
                        + ",\"costoReferencial\":5.00,\"stockActual\":10,\"stockMinimo\":2}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(res).get("id").asInt();
    }

    // Helper: ítem de la cola activa del KDS por id de detalle (null si no está en la cola)
    private JsonNode itemEnFifo(String token, int detalleId) throws Exception {
        String res = mvc.perform(get("/api/v1/pedidos/barra/fifo")
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        for (JsonNode d : mapper.readTree(res)) {
            if (d.get("id").asInt() == detalleId) return d;
        }
        return null;
    }

    @Test
    @DisplayName("1. Login de Administrador con contraseña retorna 200 y ROLE_ADMIN")
    void testLoginAdmin() throws Exception {
        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rol").value("ROLE_ADMIN"));
    }

    @Test
    @DisplayName("2. Login táctil por PIN de Mesero (2222) retorna 200 y ROLE_MESERO")
    void testPinLoginMesero() throws Exception {
        mvc.perform(post("/api/auth/pin-login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pin\":\"2222\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rol").value("ROLE_MESERO"));
    }

    @Test
    @DisplayName("3. PIN no registrado retorna 401 con mensaje específico")
    void testPinInvalido() throws Exception {
        mvc.perform(post("/api/auth/pin-login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pin\":\"9999\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("PIN no reconocido o inválido"));
    }

    @Test
    @DisplayName("4. Rate Limiting de PIN: bloquea terminal con 429 tras 5 fallos consecutivos")
    void testPinRateLimiting() throws Exception {
        // Ejecutar 5 intentos fallidos desde una IP de prueba
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/auth/pin-login")
                    .with(request -> { request.setRemoteAddr("192.168.1.50"); return request; })
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"pin\":\"8888\"}"))
                    .andExpect(status().isUnauthorized());
        }

        // El 6to intento debe recibir 429 Too Many Requests
        mvc.perform(post("/api/auth/pin-login")
                .with(request -> { request.setRemoteAddr("192.168.1.50"); return request; })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pin\":\"2222\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429));
    }

    @Test
    @DisplayName("6. Carta de productos y categorías son públicas sin exigir token")
    void testCartaPublica() throws Exception {
        mvc.perform(get("/api/v1/productos"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/categorias"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("7. Salón de mesas es privado y exige token JWT")
    void testMesasExigenAutenticacion() throws Exception {
        mvc.perform(get("/api/v1/mesas"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("8. Flujo completo de negocio: Mesas, Carta, Pedido, KDS, Caja, Venta con vuelto y Arqueo Ciego")
    void testFlujoCompletoNegocio() throws Exception {
        String tokenAdmin = login("admin", "admin123");
        String tokenMesero = login("mesero1", "mesero123");
        String tokenBartender = login("bartender1", "barra123");
        String tokenCajero = login("cajero1", "caja123");

        // A. Admin crea Mesa de prueba
        String numMesa = "MesaTest_" + System.currentTimeMillis();
        String mesaRes = mvc.perform(post("/api/v1/mesas")
                .header("Authorization", "Bearer " + tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"numeroMesa\":\"" + numMesa + "\",\"capacidad\":4}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("LIBRE"))
                .andReturn().getResponse().getContentAsString();
        int mesaId = mapper.readTree(mesaRes).get("id").asInt();

        // B. Admin crea Categoría
        String catRes = mvc.perform(post("/api/v1/categorias")
                .header("Authorization", "Bearer " + tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Chilcanos Test " + System.nanoTime() + "\",\"descripcion\":\"Tragos a base de pisco\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int catId = mapper.readTree(catRes).get("id").asInt();

        // C. Admin crea Producto con stock inicial de 10 unidades
        String prodRes = mvc.perform(post("/api/v1/productos")
                .header("Authorization", "Bearer " + tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"categoriaId\":" + catId + ",\"nombre\":\"Chilcano Clásico Test\",\"precioVenta\":20.00,\"costoReferencial\":6.00,\"stockActual\":10,\"stockMinimo\":3}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockActual").value(10))
                .andReturn().getResponse().getContentAsString();
        int prodId = mapper.readTree(prodRes).get("id").asInt();

        // D. Cajero abre Turno de Caja con fondo inicial de S/ 100.00
        mvc.perform(post("/api/v1/caja/abrir")
                .header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fondoInicial\":100.00}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("ABIERTO"))
                .andExpect(jsonPath("$.fondoInicial").value(100.00));

        // E. Mesero toma pedido en la Mesa (2 Chilcanos = S/ 40.00)
        String pedRes = mvc.perform(post("/api/v1/pedidos")
                .header("Authorization", "Bearer " + tokenMesero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mesaId\":" + mesaId + ",\"numeroComensales\":2,\"items\":[{\"productoId\":" + prodId + ",\"cantidad\":2,\"notasPreparacion\":\"con poco hielo\"}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.totalAcumulado").value(40.00))
                .andReturn().getResponse().getContentAsString();
        int pedidoId = mapper.readTree(pedRes).get("id").asInt();
        int detalleId = mapper.readTree(pedRes).get("detalles").get(0).get("id").asInt();

        // Verificar que la mesa pasó a OCUPADA
        mvc.perform(get("/api/v1/mesas/" + mesaId)
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("OCUPADA"));

        // Verificar que el stock se descontó de 10 a 8
        mvc.perform(get("/api/v1/productos/" + prodId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.costoReferencial").doesNotExist())
                .andExpect(jsonPath("$.stockMinimo").doesNotExist())
                .andExpect(jsonPath("$.stockActual").value(8));

        // F. Bartender revisa la cola FIFO de barra en el KDS
        mvc.perform(get("/api/v1/pedidos/barra/fifo")
                .header("Authorization", "Bearer " + tokenBartender))
                .andExpect(status().isOk());

        // Bartender despacha el trago a LISTO
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detalleId + "/estado")
                .header("Authorization", "Bearer " + tokenBartender)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estadoPreparacion\":\"EN_PREPARACION\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estadoPreparacion").value("EN_PREPARACION"));
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detalleId + "/estado")
                .header("Authorization", "Bearer " + tokenBartender)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estadoPreparacion\":\"LISTO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estadoPreparacion").value("LISTO"));

        // G. Mesero pide pre-cuenta (mesa cambia a PIDIENDO_CUENTA)
        mvc.perform(post("/api/v1/ventas/mesa/" + mesaId + "/pre-cuenta")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAcumulado").value(40.00));

        mvc.perform(get("/api/v1/mesas/" + mesaId)
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("PIDIENDO_CUENTA"));

        // H. Cajero cobra la cuenta en efectivo (Total S/ 40.00, cliente entrega billete de S/ 50.00 -> Vuelto S/ 10.00)
        mvc.perform(post("/api/v1/ventas/cobrar")
                .header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pedidoId\":" + pedidoId + ",\"tipoComprobante\":\"BOLETA\",\"pagos\":[{\"metodoPago\":\"EFECTIVO\",\"montoPagado\":40.00,\"montoRecibido\":50.00}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalVenta").value(40.00))
                .andExpect(jsonPath("$.serieComprobante").value("B001"))
                .andExpect(jsonPath("$.pagos[0].vueltoEntregado").value(10.00));

        // El cobro conserva la mesa ocupada hasta la entrega del último ítem.
        mvc.perform(get("/api/v1/mesas/" + mesaId).header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("OCUPADA"));
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detalleId + "/recoger")
                        .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estadoPreparacion").value("RECOGIDO"));
        mvc.perform(patch("/api/v1/pedidos/mesa/" + mesaId + "/entregar-recogidos")
                        .header("Authorization", "Bearer " + tokenMesero)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/mesas/" + mesaId + "/liberar").header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("LIBRE"));

        // I. Cajero cierra turno con Arqueo Ciego
        // Fondo inicial: 100.00 + Cobrado en efectivo: 40.00 = Total esperado: 140.00
        // Cajero cuenta físicamente 140.00 -> Diferencia debe ser 0.00 exacta
        // Si otras pruebas dejaron cuentas abiertas, el candado exige 409 sin forzar y luego cierre forzado
        boolean pendientes = hayCuentasPendientes(tokenCajero);
        if (pendientes) {
            mvc.perform(post("/api/v1/caja/cerrar")
                    .header("Authorization", "Bearer " + tokenCajero)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"conteoEfectivoCiego\":140.00}"))
                    .andExpect(status().isConflict());
        }
        mvc.perform(post("/api/v1/caja/cerrar")
                .header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conteoEfectivoCiego\":140.00,\"forzarCierre\":" + pendientes + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CERRADO"))
                .andExpect(jsonPath("$.conteoEfectivoCiego").value(140.00))
                .andExpect(jsonPath("$.diferencia").value(0.00));
    }

    @Test
    @DisplayName("9. Seguridad JSON y revocación inmediata: no expone password/pin y bloquea JWT de usuario inactivo")
    void testSeguridadJsonYRevocacionUsuario() throws Exception {
        String tokenAdmin = login("admin", "admin123");

        // Verificar que GET /api/v1/usuarios no expone password ni pin, pero sí tienePin
        mvc.perform(get("/api/v1/usuarios")
                .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].password").doesNotExist())
                .andExpect(jsonPath("$[0].pin").doesNotExist())
                .andExpect(jsonPath("$[0].tienePin").value(true));

        // Crear empleado temporal, obtener su JWT, desactivarlo y comprobar rechazo 401 inmediato
        String usernameTmp = "emp_" + System.currentTimeMillis();
        String userRes = mvc.perform(post("/api/v1/usuarios")
                .header("Authorization", "Bearer " + tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombreCompleto\":\"Empleado Temporal\",\"username\":\"" + usernameTmp + "\",\"password\":\"clave123\",\"rol\":\"ROLE_MESERO\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tienePin").value(false))
                .andReturn().getResponse().getContentAsString();
        int userId = mapper.readTree(userRes).get("id").asInt();

        String tokenEmp = login(usernameTmp, "clave123");

        // Bloquear empleado
        mvc.perform(patch("/api/v1/usuarios/" + userId + "/estado")
                .param("activo", "false")
                .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk());

        // Su token previo debe ser rechazado de inmediato (401)
        mvc.perform(get("/api/v1/mesas")
                .header("Authorization", "Bearer " + tokenEmp))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("10. Flujo Venta Rápida, KDS con origen, protección liberarMesa y fusión de mesas")
    void testVentaRapidaKFusionYProteccionLiberar() throws Exception {
        String tokenAdmin = login("admin", "admin123");
        String tokenMesero = login("mesero1", "mesero123");
        String tokenCajero = login("cajero1", "caja123");

        // Asegurar turno de caja abierto si no lo hay
        String estadoCaja = mvc.perform(get("/api/v1/caja/hay-turno-abierto")
                .header("Authorization", "Bearer " + tokenCajero))
                .andReturn().getResponse().getContentAsString();
        if (!mapper.readTree(estadoCaja).get("abierto").asBoolean()) {
            mvc.perform(post("/api/v1/caja/abrir")
                    .header("Authorization", "Bearer " + tokenCajero)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"fondoInicial\":50.00}"))
                    .andExpect(status().isCreated());
        }

        // 1. Venta Rápida sin mesa creada por Mesero aparece en /ventas-rapidas/pendientes y en KDS
        String vrRes = mvc.perform(post("/api/v1/pedidos")
                .header("Authorization", "Bearer " + tokenMesero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mesaId\":null,\"tipoPedido\":\"VENTA_RAPIDA\",\"items\":[{\"productoId\":1,\"cantidad\":1}]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int vrId = mapper.readTree(vrRes).get("id").asInt();
        double vrTotal = mapper.readTree(vrRes).get("totalAcumulado").asDouble();

        mvc.perform(get("/api/v1/pedidos/ventas-rapidas/pendientes")
                .header("Authorization", "Bearer " + tokenCajero))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + vrId + ")]").exists());

        // Cobrar Venta Rápida en Caja con PLIN -> sigue apareciendo en KDS mientras esté PENDIENTE
        mvc.perform(post("/api/v1/ventas/cobrar")
                .header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pedidoId\":" + vrId + ",\"tipoComprobante\":\"TICKET_VENTA\",\"pagos\":[{\"metodoPago\":\"PLIN\",\"montoPagado\":" + vrTotal + "}]}"))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/pedidos/barra/fifo")
                .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.pedidoId == " + vrId + ")]").exists());

        // 2. Protección liberarMesa con deuda activa (409) y fusión segura de dos mesas
        String m1Res = mvc.perform(post("/api/v1/mesas")
                .header("Authorization", "Bearer " + tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"numeroMesa\":\"FusionA_" + System.nanoTime() + "\",\"capacidad\":4}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int m1Id = mapper.readTree(m1Res).get("id").asInt();

        String m2Res = mvc.perform(post("/api/v1/mesas")
                .header("Authorization", "Bearer " + tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"numeroMesa\":\"FusionB_" + System.nanoTime() + "\",\"capacidad\":4}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int m2Id = mapper.readTree(m2Res).get("id").asInt();

        mvc.perform(post("/api/v1/pedidos")
                .header("Authorization", "Bearer " + tokenMesero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mesaId\":" + m1Id + ",\"items\":[{\"productoId\":1,\"cantidad\":1}]}"))
                .andExpect(status().isCreated());

        // Intentar liberar m1 con comanda impaga debe rechazar con 409
        mvc.perform(post("/api/v1/mesas/" + m1Id + "/liberar")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/pedidos")
                .header("Authorization", "Bearer " + tokenMesero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mesaId\":" + m2Id + ",\"items\":[{\"productoId\":2,\"cantidad\":1}]}"))
                .andExpect(status().isCreated());

        // Fusionar m1 hacia m2: m2 conserva los 2 ítems y m1 queda LIBRE
        mvc.perform(post("/api/v1/mesas/fusionar")
                .param("origenId", String.valueOf(m1Id))
                .param("destinoId", String.valueOf(m2Id))
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/pedidos/mesa/" + m2Id + "/activa")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detalles.length()").value(2));

        // Candado de cierre: m2 sigue abierta -> 409 sin confirmar; con forzarCierre=true -> 200
        mvc.perform(post("/api/v1/caja/cerrar")
                .header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conteoEfectivoCiego\":50.00}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("cuentas pendientes")));

        mvc.perform(post("/api/v1/caja/cerrar")
                .header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conteoEfectivoCiego\":50.00,\"forzarCierre\":true}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("11. Ciclo ENTREGADO: despacho desde KDS, entrega en bloque, estación COCINA y salón consolidado")
    void testCicloEntregadoYEstaciones() throws Exception {
        String tokenAdmin = login("admin", "admin123");
        String tokenMesero = login("mesero1", "mesero123");
        String tokenBartender = login("bartender1", "barra123");
        String tokenCajero = login("cajero1", "caja123");

        // D2 (QA-017): Requiere turno físico abierto para operar pedidos de salón
        String hayTurnoRes = mvc.perform(get("/api/v1/caja/hay-turno-abierto")
                .header("Authorization", "Bearer " + tokenCajero))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        boolean openedHere = false;
        if (!mapper.readTree(hayTurnoRes).path("anyShiftOpen").asBoolean(false)) {
            mvc.perform(post("/api/v1/caja/abrir")
                    .header("Authorization", "Bearer " + tokenCajero)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"fondoInicial\":50.00}"))
                    .andExpect(status().isCreated());
            openedHere = true;
        }

        JsonNode piqueos = categoriaPorNombre("Piqueos y Cocina", "Piqueos y Tapas");
        org.junit.jupiter.api.Assertions.assertEquals("COCINA", piqueos.get("estacion").asText());
        int prodCocina = crearProducto(tokenAdmin, piqueos.get("id").asInt(), "Tequeños Test " + System.nanoTime(), "15.00");

        String mesaRes = mvc.perform(post("/api/v1/mesas")
                .header("Authorization", "Bearer " + tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"numeroMesa\":\"Entrega_" + System.nanoTime() + "\",\"capacidad\":2}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int mesaId = mapper.readTree(mesaRes).get("id").asInt();

        // Comanda con 2 ítems de cocina
        String pedRes = mvc.perform(post("/api/v1/pedidos")
                .header("Authorization", "Bearer " + tokenMesero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mesaId\":" + mesaId + ",\"items\":[{\"productoId\":" + prodCocina + ",\"cantidad\":1},{\"productoId\":" + prodCocina + ",\"cantidad\":2}]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        JsonNode ped = mapper.readTree(pedRes);
        int pedidoId = ped.get("id").asInt();
        int detA = ped.get("detalles").get(0).get("id").asInt();
        int detB = ped.get("detalles").get(1).get("id").asInt();

        // El salón consolidado incluye la comanda de esta mesa
        mvc.perform(get("/api/v1/pedidos/mesas/activos")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + pedidoId + " && @.mesa.id == " + mesaId + ")]").exists());

        // El KDS muestra el ítem con estación COCINA
        JsonNode enCola = itemEnFifo(tokenBartender, detA);
        org.junit.jupiter.api.Assertions.assertNotNull(enCola, "El ítem debe estar en la cola del KDS");
        org.junit.jupiter.api.Assertions.assertEquals("COCINA", enCola.get("estacion").asText());

        // No se puede entregar lo que aún no está LISTO
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detA + "/entregar")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isConflict());

        // El cajero no despacha ítems (solo Mesero, Bartender o Admin)
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detA + "/entregar")
                .header("Authorization", "Bearer " + tokenCajero))
                .andExpect(status().isForbidden());

        // Bartender marca ambos LISTO
        for (int d : new int[] { detA, detB }) {
            mvc.perform(patch("/api/v1/pedidos/detalles/" + d + "/estado")
                    .header("Authorization", "Bearer " + tokenBartender)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"estadoPreparacion\":\"EN_PREPARACION\"}"))
                    .andExpect(status().isOk());
            mvc.perform(patch("/api/v1/pedidos/detalles/" + d + "/estado")
                    .header("Authorization", "Bearer " + tokenBartender)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"estadoPreparacion\":\"LISTO\"}"))
                    .andExpect(status().isOk());
        }

        // Mesero entrega A -> ENTREGADO; sale de la cola; la comanda queda LISTO (A entregado, B listo)
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detA + "/entregar")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estadoPreparacion").value("ENTREGADO"));
        org.junit.jupiter.api.Assertions.assertNull(itemEnFifo(tokenBartender, detA), "Un ítem ENTREGADO sale del KDS");
        mvc.perform(get("/api/v1/pedidos/" + pedidoId)
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(jsonPath("$.estado").value("LISTO"));

        // Doble toque: entregar de nuevo es idempotente
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detA + "/entregar")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estadoPreparacion").value("ENTREGADO"));

        // Entrega en bloque del resto -> comanda ENTREGADO (sigue activa hasta cobrarse)
        mvc.perform(patch("/api/v1/pedidos/" + pedidoId + "/entregar-listos")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ENTREGADO"));
        org.junit.jupiter.api.Assertions.assertNull(itemEnFifo(tokenBartender, detB));
        mvc.perform(get("/api/v1/pedidos/mesa/" + mesaId + "/activa")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ENTREGADO"));

        // Sin ítems LISTO pendientes -> 409
        mvc.perform(patch("/api/v1/pedidos/" + pedidoId + "/entregar-listos")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isConflict());

        // ENTREGADO no se puede forzar por el endpoint de estado sin pasar por LISTO, ni tocar comandas anuladas
        mvc.perform(post("/api/v1/pedidos/" + pedidoId + "/cancelar")
                .header("Authorization", "Bearer " + tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"Limpieza de prueba E2E\",\"pinAdmin\":\"1111\"}"))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detB + "/estado")
                .header("Authorization", "Bearer " + tokenBartender)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estadoPreparacion\":\"LISTO\"}"))
                .andExpect(status().isConflict());

        if (openedHere) {
            mvc.perform(post("/api/v1/caja/cerrar")
                    .header("Authorization", "Bearer " + tokenCajero)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"conteoEfectivoCiego\":50.00,\"forzarCierre\":true}"))
                    .andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("12. Venta Directa en Mostrador: cobro en 1 paso con referencia, KDS muestra PAGADO y se despacha")
    void testVentaDirectaMostrador() throws Exception {
        String tokenAdmin = login("admin", "admin123");
        String tokenMesero = login("mesero1", "mesero123");
        String tokenBartender = login("bartender1", "barra123");
        String tokenCajero = login("cajero1", "caja123");

        asegurarTurnoAbierto(tokenCajero);

        JsonNode cervezas = categoriaPorNombre("Cervezas y RTD", "Cervezas y Bebidas");
        int prodBarra = crearProducto(tokenAdmin, cervezas.get("id").asInt(), "Corona Test " + System.nanoTime(), "12.00");

        // Cobro directo sin pedido previo (pedidoId null + itemsDirectos)
        String ventaRes = mvc.perform(post("/api/v1/ventas/cobrar")
                .header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pedidoId\":null,\"tipoComprobante\":\"TICKET_VENTA\",\"referenciaCliente\":\"Mostrador - Luis\","
                        + "\"itemsDirectos\":[{\"productoId\":" + prodBarra + ",\"cantidad\":1}],"
                        + "\"pagos\":[{\"metodoPago\":\"EFECTIVO\",\"montoPagado\":12.00,\"montoRecibido\":20.00}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalVenta").value(12.00))
                .andExpect(jsonPath("$.pagos[0].vueltoEntregado").value(8.00))
                .andExpect(jsonPath("$.pedido.referenciaCliente").value("Mostrador - Luis"))
                .andReturn().getResponse().getContentAsString();
        JsonNode venta = mapper.readTree(ventaRes);
        int pedidoId = venta.get("pedido").get("id").asInt();
        int detalleId = venta.get("pedido").get("detalles").get(0).get("id").asInt();

        // El KDS lo muestra ya PAGADO, con su referencia y estación BARRA
        JsonNode enCola = itemEnFifo(tokenBartender, detalleId);
        org.junit.jupiter.api.Assertions.assertNotNull(enCola);
        org.junit.jupiter.api.Assertions.assertEquals("PAGADO", enCola.get("pedidoEstado").asText());
        org.junit.jupiter.api.Assertions.assertEquals("Mostrador - Luis", enCola.get("referenciaCliente").asText());
        org.junit.jupiter.api.Assertions.assertEquals("BARRA", enCola.get("estacion").asText());

        // Bartender prepara y despacha; la comanda sigue PAGADO (no se reabre)
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detalleId + "/estado")
                .header("Authorization", "Bearer " + tokenBartender)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estadoPreparacion\":\"EN_PREPARACION\"}"))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detalleId + "/estado")
                .header("Authorization", "Bearer " + tokenBartender)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estadoPreparacion\":\"LISTO\"}"))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/v1/pedidos/detalles/" + detalleId + "/entregar")
                .header("Authorization", "Bearer " + tokenBartender))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estadoPreparacion").value("ENTREGADO"));
        org.junit.jupiter.api.Assertions.assertNull(itemEnFifo(tokenBartender, detalleId));
        mvc.perform(get("/api/v1/pedidos/" + pedidoId)
                .header("Authorization", "Bearer " + tokenCajero))
                .andExpect(jsonPath("$.estado").value("PAGADO"));

        // Sin referencia, la venta directa queda como "Mostrador"
        mvc.perform(post("/api/v1/ventas/cobrar")
                .header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"itemsDirectos\":[{\"productoId\":" + prodBarra + ",\"cantidad\":1}],"
                        + "\"pagos\":[{\"metodoPago\":\"YAPE\",\"montoPagado\":12.00}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.pedido.referenciaCliente").value("Mostrador"));

        // Resumen de pendientes: solo Admin/Cajero
        mvc.perform(get("/api/v1/caja/resumen-pendientes")
                .header("Authorization", "Bearer " + tokenMesero))
                .andExpect(status().isForbidden());

        // Cerrar el turno para dejar estado limpio (forzando solo si otras pruebas dejaron cuentas abiertas)
        boolean pendientes = hayCuentasPendientes(tokenCajero);
        mvc.perform(post("/api/v1/caja/cerrar")
                .header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conteoEfectivoCiego\":62.00,\"forzarCierre\":" + pendientes + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CERRADO"));
    }

    // Helper: cobro directo en mostrador con un tipo de comprobante y datos de cliente opcionales
    private org.springframework.test.web.servlet.ResultActions cobrarDirecto(String token, int productoId, int cantidad,
            String total, String tipo, String clienteJson) throws Exception {
        return mvc.perform(post("/api/v1/ventas/cobrar")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipoComprobante\":\"" + tipo + "\"" + (clienteJson != null ? "," + clienteJson : "")
                        + ",\"itemsDirectos\":[{\"productoId\":" + productoId + ",\"cantidad\":" + cantidad + "}],"
                        + "\"pagos\":[{\"metodoPago\":\"EFECTIVO\",\"montoPagado\":" + total + "}]}"));
    }

    // Helper: stock actual de un producto
    private int stockDe(String token, int productoId) throws Exception {
        String res = mvc.perform(get("/api/v1/productos/" + productoId)
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(res).get("stockActual").asInt();
    }

    // Helper: efectivo acumulado por el sistema en el turno abierto (solo Admin ve los totales sin máscara)
    private java.math.BigDecimal efectivoTurno(String tokenAdmin) throws Exception {
        String res = mvc.perform(get("/api/v1/caja/turno-actual")
                .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(res).get("totalEfectivoSistema").decimalValue();
    }

    private void cerrarTurno(String tokenCajero) throws Exception {
        boolean pendientes = hayCuentasPendientes(tokenCajero);
        mvc.perform(post("/api/v1/caja/cerrar")
                .header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conteoEfectivoCiego\":0.00,\"forzarCierre\":" + pendientes + "}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("13. ComprobanteFactory: boleta con DNI desde S/ 700, factura con RUC y series B001/F001/T001 separadas")
    void testComprobantesPorFactory() throws Exception {
        String tokenAdmin = login("admin", "admin123");
        String tokenCajero = login("cajero1", "caja123");

        asegurarTurnoAbierto(tokenCajero);

        int catId = categoriaPorNombre("Cervezas y RTD", "Cervezas y Bebidas").get("id").asInt();
        int premium = crearProducto(tokenAdmin, catId, "Whisky Premium Test " + System.nanoTime(), "350.00");

        // Boleta de S/ 700 sin DNI: rechazada y sin efectos (la venta rápida se revierte, el stock no cambia)
        cobrarDirecto(tokenCajero, premium, 2, "700.00", "BOLETA", null)
                .andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertEquals(10, stockDe(tokenAdmin, premium));

        // DNI con formato inválido
        cobrarDirecto(tokenCajero, premium, 1, "350.00", "BOLETA", "\"documentoCliente\":\"123\",\"nombreCliente\":\"Ana Torres\"")
                .andExpect(status().isBadRequest());

        // Boleta de S/ 700 con DNI y nombre: serie B001 y cliente identificado
        cobrarDirecto(tokenCajero, premium, 2, "700.00", "BOLETA", "\"documentoCliente\":\"45678912\",\"nombreCliente\":\"Ana Torres\"")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.serieComprobante").value("B001"))
                .andExpect(jsonPath("$.tipoDocumentoCliente").value("DNI"))
                .andExpect(jsonPath("$.numeroDocumentoCliente").value("45678912"))
                .andExpect(jsonPath("$.nombreCliente").value("Ana Torres"));

        int cerveza = crearProducto(tokenAdmin, catId, "Pilsen Test " + System.nanoTime(), "10.00");

        // Factura: RUC inválido o sin razón social → 400
        cobrarDirecto(tokenCajero, cerveza, 1, "10.00", "FACTURA", "\"documentoCliente\":\"30123456789\",\"nombreCliente\":\"Eventos SAC\"")
                .andExpect(status().isBadRequest());
        cobrarDirecto(tokenCajero, cerveza, 1, "10.00", "FACTURA", "\"documentoCliente\":\"20123456789\"")
                .andExpect(status().isBadRequest());

        // Factura válida: serie F001 con correlativo propio
        String f1 = cobrarDirecto(tokenCajero, cerveza, 1, "10.00", "FACTURA",
                "\"documentoCliente\":\"20123456789\",\"nombreCliente\":\"Eventos Cajamarca SAC\",\"direccionCliente\":\"Jr. Amalia Puga 123\"")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.serieComprobante").value("F001"))
                .andExpect(jsonPath("$.tipoDocumentoCliente").value("RUC"))
                .andExpect(jsonPath("$.direccionCliente").value("Jr. Amalia Puga 123"))
                .andReturn().getResponse().getContentAsString();
        String f2 = cobrarDirecto(tokenCajero, cerveza, 1, "10.00", "FACTURA",
                "\"documentoCliente\":\"10456789123\",\"nombreCliente\":\"Luis Rojas\"")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int n1 = Integer.parseInt(mapper.readTree(f1).get("numeroComprobante").asText());
        int n2 = Integer.parseInt(mapper.readTree(f2).get("numeroComprobante").asText());
        org.junit.jupiter.api.Assertions.assertEquals(n1 + 1, n2);

        // Ticket: serie T001 y sin datos de cliente aunque se envíen
        cobrarDirecto(tokenCajero, cerveza, 1, "10.00", "TICKET_VENTA", "\"documentoCliente\":\"45678912\",\"nombreCliente\":\"X\"")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.serieComprobante").value("T001"))
                .andExpect(jsonPath("$.nombreCliente").doesNotExist());

        // Tipo desconocido
        cobrarDirecto(tokenCajero, cerveza, 1, "10.00", "RECIBO", null)
                .andExpect(status().isBadRequest());

        cerrarTurno(tokenCajero);
    }

    @Test
    @DisplayName("14. Anulación de venta: PIN Admin, devuelve stock, descuenta del turno, audita y bloquea turnos cerrados")
    void testAnulacionDeVenta() throws Exception {
        String tokenAdmin = login("admin", "admin123");
        String tokenCajero = login("cajero1", "caja123");

        String tokenMesero = login("mesero1", "mesero123");
        asegurarTurnoAbierto(tokenCajero);

        int catId = categoriaPorNombre("Cervezas y RTD", "Cervezas y Bebidas").get("id").asInt();
        int prod = crearProducto(tokenAdmin, catId, "Cusquena Anular " + System.nanoTime(), "12.00");

        java.math.BigDecimal efectivoAntes = efectivoTurno(tokenAdmin);
        String ventaRes = cobrarDirecto(tokenCajero, prod, 2, "24.00", "BOLETA", null)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode venta = mapper.readTree(ventaRes);
        int ventaId = venta.get("id").asInt();
        String comprobante = venta.get("serieComprobante").asText() + "-" + venta.get("numeroComprobante").asText();
        org.junit.jupiter.api.Assertions.assertEquals(8, stockDe(tokenAdmin, prod));
        org.junit.jupiter.api.Assertions.assertEquals(0, efectivoTurno(tokenAdmin).compareTo(efectivoAntes.add(new java.math.BigDecimal("24.00"))));

        String url = "/api/v1/ventas/" + ventaId + "/anular";

        // Mesero no puede anular comprobantes
        mvc.perform(post(url).header("Authorization", "Bearer " + tokenMesero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"Cobro duplicado\",\"pinAdmin\":\"1111\"}"))
                .andExpect(status().isForbidden());

        // Motivo obligatorio y PIN de Administrador correcto
        mvc.perform(post(url).header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"\",\"pinAdmin\":\"1111\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"Cobro duplicado\",\"pinAdmin\":\"4444\"}"))
                .andExpect(status().isUnauthorized());

        // Anulación válida
        mvc.perform(post(url).header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"Cobro duplicado\",\"pinAdmin\":\"1111\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ANULADA"))
                .andExpect(jsonPath("$.motivoAnulacion").value("Cobro duplicado"))
                .andExpect(jsonPath("$.anuladaPor.username").value("admin"))
                .andExpect(jsonPath("$.pedido.estado").value("ANULADO"));

        // Stock devuelto y efectivo del turno descontado
        org.junit.jupiter.api.Assertions.assertEquals(10, stockDe(tokenAdmin, prod));
        org.junit.jupiter.api.Assertions.assertEquals(0, efectivoTurno(tokenAdmin).compareTo(efectivoAntes));

        // Queda en la bitácora de auditoría con su comprobante
        String audit = mvc.perform(get("/api/v1/auditoria/anulaciones")
                .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        boolean auditada = false;
        for (JsonNode a : mapper.readTree(audit)) {
            if ("VENTA".equals(a.get("tipo").asText()) && comprobante.equals(a.path("comprobante").asText())) auditada = true;
        }
        org.junit.jupiter.api.Assertions.assertTrue(auditada, "La anulación de " + comprobante + " no quedó auditada");

        // No se puede anular dos veces
        mvc.perform(post(url).header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"Otra vez\",\"pinAdmin\":\"1111\"}"))
                .andExpect(status().isConflict());

        // Una venta de un turno ya cerrado no se puede anular
        String otra = cobrarDirecto(tokenCajero, prod, 1, "12.00", "TICKET_VENTA", null)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int otraId = mapper.readTree(otra).get("id").asInt();
        cerrarTurno(tokenCajero);
        asegurarTurnoAbierto(tokenCajero);
        mvc.perform(post("/api/v1/ventas/" + otraId + "/anular").header("Authorization", "Bearer " + tokenCajero)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"Fuera de turno\",\"pinAdmin\":\"1111\"}"))
                .andExpect(status().isConflict());
        cerrarTurno(tokenCajero);
    }
}
