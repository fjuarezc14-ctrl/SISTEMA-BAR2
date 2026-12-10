package com.percy.cursos.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.percy.cursos.model.Categoria;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.CategoriaRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.UsuarioRepository;

/**
 * Pruebas transversales de casos borde en todo el sistema:
 * Mesas (traslado/fusión/eliminación), Inventario/Mermas/Stock, Caja/Cobro y Seguridad/RBAC.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AppEdgeCasesIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MesaRepository mesaRepository;

    @Autowired
    private CategoriaRepository categoriaRepository;

    @Autowired
    private ProductoRepository productoRepository;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private String adminToken;
    private String waiterToken;

    @BeforeEach
    void setup() throws Exception {
        adminToken = login("admin", "admin123");
        String waiterUser = "mesero_app_edge";
        if (usuarioRepository.findByUsername(waiterUser).isEmpty()) {
            usuarioRepository.save(new Usuario("Mesero App Edge", waiterUser, passwordEncoder.encode("mesero123"), null, "ROLE_MESERO"));
        }
        waiterToken = login(waiterUser, "mesero123");
    }

    @Test
    @DisplayName("1. Mesas: bloquea traslado/fusión consigo misma, traslado desde libre, destino ocupado y borrado de mesa ocupada")
    void tableEdgeCases() throws Exception {
        Mesa libre = mesaRepository.save(new Mesa("APP-L-" + UUID.randomUUID().toString().substring(0, 4), 4, "LIBRE"));
        Mesa ocupadaA = mesaRepository.save(new Mesa("APP-OA-" + UUID.randomUUID().toString().substring(0, 4), 4, "OCUPADA"));
        Mesa ocupadaB = mesaRepository.save(new Mesa("APP-OB-" + UUID.randomUUID().toString().substring(0, 4), 4, "OCUPADA"));

        // Trasladar y fusionar consigo misma -> 409
        mvc.perform(post("/api/v1/mesas/trasladar")
                        .param("origenId", String.valueOf(ocupadaA.getId()))
                        .param("destinoId", String.valueOf(ocupadaA.getId()))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/mesas/fusionar")
                        .param("origenId", String.valueOf(ocupadaA.getId()))
                        .param("destinoId", String.valueOf(ocupadaA.getId()))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Trasladar desde mesa libre -> 409
        mvc.perform(post("/api/v1/mesas/trasladar")
                        .param("origenId", String.valueOf(libre.getId()))
                        .param("destinoId", String.valueOf(ocupadaA.getId()))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Trasladar hacia mesa ocupada -> 409
        mvc.perform(post("/api/v1/mesas/trasladar")
                        .param("origenId", String.valueOf(ocupadaA.getId()))
                        .param("destinoId", String.valueOf(ocupadaB.getId()))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Eliminar mesa ocupada -> 409
        mvc.perform(delete("/api/v1/mesas/" + ocupadaA.getId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("2. Inventario y Pedidos: rechaza merma mayor al stock y pedido que excede stock disponible")
    void inventoryAndOrderStockEdgeCases() throws Exception {
        Categoria cat = categoriaRepository.findAll().stream().findFirst()
                .orElseGet(() -> categoriaRepository.save(new Categoria("Cat Edge", "BAR")));
        Producto prod = new Producto();
        prod.setNombre("Whisky Edge " + UUID.randomUUID().toString().substring(0, 4));
        prod.setPrecioVenta(new BigDecimal("35.00"));
        prod.setStockActual(3);
        prod.setStockMinimo(1);
        prod.setCategoria(cat);
        prod.setDisponible(true);
        prod = productoRepository.save(prod);

        // Merma de 10 cuando stock=3 -> 409 Conflict
        mvc.perform(post("/api/v1/compras/mermas")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productoId\":" + prod.getId() + ",\"cantidad\":10,\"motivo\":\"ROTURA\"}"))
                .andExpect(status().isConflict());

        // Pedido de 5 unidades cuando stock=3 -> 409 Conflict
        Mesa mesa = mesaRepository.save(new Mesa("APP-STK-" + UUID.randomUUID().toString().substring(0, 4), 4, "LIBRE"));
        mvc.perform(post("/api/v1/pedidos")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mesaId\":" + mesa.getId() + ",\"numeroComensales\":2,"
                                + "\"items\":[{\"productoId\":" + prod.getId() + ",\"cantidad\":5}]}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("3. Seguridad y Caja: JWT inválido retorna 401, RBAC mesero retorna 403 y fondo negativo 400")
    void securityAndCashEdgeCases() throws Exception {
        // Token JWT malformado -> 401
        mvc.perform(get("/api/v1/mesas")
                        .header("Authorization", "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized());

        // Mesero sin permisos en endpoints administrativos -> 403
        mvc.perform(get("/api/v1/usuarios")
                        .header("Authorization", "Bearer " + waiterToken))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/compras/mermas")
                        .header("Authorization", "Bearer " + waiterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productoId\":1,\"cantidad\":1,\"motivo\":\"ROTURA\"}"))
                .andExpect(status().isForbidden());

        // Fondo inicial negativo al abrir caja -> 400 Bad Request
        mvc.perform(post("/api/v1/caja/abrir")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fondoInicial\":-50}"))
                .andExpect(status().isBadRequest());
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
