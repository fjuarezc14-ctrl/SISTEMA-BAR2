package com.percy.cursos.config;

import java.math.BigDecimal;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.percy.cursos.model.Categoria;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.Proveedor;
import com.percy.cursos.model.Rol;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.CategoriaRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.ProveedorRepository;
import com.percy.cursos.repository.RolRepository;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.CashRegisterBootstrapService;

/**
 * Semilla inicial: Siembra Roles, Personal, Mesas, Categorias y Catalogo de Bebidas para JaranaBar.
 */
@Configuration
public class DataInitializer {

    /**
     * Multicaja y canales de pago digital: siembra idempotente de CAJA-01, CAJA-02, CAJA-PUERTA y
     * CAJA-DIGITAL, filas de configuración Yape/Plin y migración de turnos/ventas antiguos a CAJA-01.
     * No depende de app.seed-users: la migración debe correr siempre, incluso sin datos de demostración.
     * Order(2): se ejecuta después de la semilla de personal y carta.
     */
    @Bean
    @Order(2)
    public CommandLineRunner seedCashRegisters(CashRegisterBootstrapService cashRegisterBootstrapService) {
        return args -> cashRegisterBootstrapService.run();
    }

    @Bean
    @Order(1)
    @ConditionalOnProperty(name = "app.seed-users", havingValue = "true")
    public CommandLineRunner seedPersonal(
            RolRepository rolRepo,
            UsuarioRepository usuarioRepo,
            MesaRepository mesaRepo,
            CategoriaRepository categoriaRepo,
            ProductoRepository productoRepo,
            ProveedorRepository proveedorRepo,
            PasswordEncoder encoder,
            Environment env) {
        return args -> {
            // 1. Sembrar los 4 Roles de JaranaBar si no existen
            if (rolRepo.count() == 0) {
                rolRepo.save(new Rol("ROLE_ADMIN", "Administrador general del bar"));
                rolRepo.save(new Rol("ROLE_MESERO", "Personal de sala y toma de comandas"));
                rolRepo.save(new Rol("ROLE_BARTENDER", "Personal de barra y despacho KDS"));
                rolRepo.save(new Rol("ROLE_CAJERO", "Personal de caja y cobros"));
            }

            // 2. Sembrar el personal inicial del bar con PIN tactil (solo si no hay usuarios)
            if (usuarioRepo.count() == 0) {
                // En producción no hay contraseña por defecto: se exige APP_ADMIN_PASSWORD
                String adminPassword = env.getProperty("app.seed.admin-password", "admin123");
                if (adminPassword == null || adminPassword.isBlank()) {
                    throw new IllegalStateException(
                            "Defina APP_ADMIN_PASSWORD para crear el administrador inicial (la base de datos no tiene usuarios)");
                }
                if (adminPassword.length() < 6) {
                    throw new IllegalStateException("APP_ADMIN_PASSWORD debe tener al menos 6 caracteres");
                }
                String adminPin = env.getProperty("app.seed.admin-pin", "1111");
                if (adminPin != null && adminPin.isBlank()) {
                    adminPin = null; // Sin PIN: el admin podrá asignarlo luego desde Usuarios
                }
                if (adminPin != null && !adminPin.matches("^[0-9]{4}$")) {
                    throw new IllegalStateException("APP_ADMIN_PIN debe tener exactamente 4 dígitos");
                }
                usuarioRepo.save(new Usuario("Administrador General", "admin", encoder.encode(adminPassword), adminPin, "ROLE_ADMIN"));

                // Cuentas de demostración con credenciales conocidas: desactivadas por defecto en producción
                if (env.getProperty("app.seed.demo-staff", Boolean.class, true)) {
                    usuarioRepo.save(new Usuario("Carlos Mesero", "mesero1", encoder.encode("mesero123"), "2222", "ROLE_MESERO"));
                    usuarioRepo.save(new Usuario("Rodrigo Bartender", "bartender1", encoder.encode("barra123"), "3333", "ROLE_BARTENDER"));
                    usuarioRepo.save(new Usuario("Ana Cajera", "cajero1", encoder.encode("caja123"), "4444", "ROLE_CAJERO"));
                }
            }

            // 3. Sembrar Mesas del Salon
            if (mesaRepo.count() == 0) {
                mesaRepo.save(new Mesa("Mesa 01", 4, "LIBRE"));
                mesaRepo.save(new Mesa("Mesa 02", 2, "LIBRE"));
                mesaRepo.save(new Mesa("Mesa 03", 4, "LIBRE"));
                mesaRepo.save(new Mesa("Mesa 04", 6, "LIBRE"));
                mesaRepo.save(new Mesa("Mesa 05", 4, "LIBRE"));
                mesaRepo.save(new Mesa("Mesa 06", 2, "LIBRE"));
                mesaRepo.save(new Mesa("Terraza 01", 8, "LIBRE"));
                mesaRepo.save(new Mesa("Barra VIP", 4, "LIBRE"));
            }

            // 4. Sembrar Categorias de la Carta
            if (categoriaRepo.count() == 0) {
                Categoria catCocteles = categoriaRepo.save(new Categoria("Cócteles de Autor y Clásicos", "Chilcanos, Sour, Gin y preparados de barra", "BARRA"));
                Categoria catCervezas = categoriaRepo.save(new Categoria("Cervezas y Bebidas", "Cervezas artesanales, industriales y gaseosas", "BARRA"));
                Categoria catDestilados = categoriaRepo.save(new Categoria("Tragos Cortos y Destilados", "Whisky, Vodka, Tequila, Ron", "BARRA"));
                Categoria catPiqueos = categoriaRepo.save(new Categoria("Piqueos y Tapas", "Tequeños, alitas y piqueos para compartir", "COCINA"));

                // 5. Sembrar Productos / Tragos con stock y precios
                if (productoRepo.count() == 0) {
                    productoRepo.save(new Producto(catCocteles, "Chilcano Clásico", new BigDecimal("22.00"), new BigDecimal("8.00"), 45, 5));
                    productoRepo.save(new Producto(catCocteles, "Pisco Sour Catedral", new BigDecimal("28.00"), new BigDecimal("10.00"), 30, 5));
                    productoRepo.save(new Producto(catCocteles, "Gin Tonic Bulldog", new BigDecimal("32.00"), new BigDecimal("12.00"), 25, 5));
                    productoRepo.save(new Producto(catCocteles, "Cuba Libre Especial", new BigDecimal("24.00"), new BigDecimal("8.00"), 35, 5));
                    productoRepo.save(new Producto(catCocteles, "Mojito Clásico Menta", new BigDecimal("25.00"), new BigDecimal("9.00"), 20, 5));

                    productoRepo.save(new Producto(catCervezas, "Cerveza Corona 355ml", new BigDecimal("14.00"), new BigDecimal("6.50"), 48, 10, false));
                    productoRepo.save(new Producto(catCervezas, "Cerveza Cusqueña Trigo", new BigDecimal("12.00"), new BigDecimal("5.50"), 60, 10, false));
                    productoRepo.save(new Producto(catCervezas, "Cerveza Barbarian IPA", new BigDecimal("18.00"), new BigDecimal("9.00"), 24, 6, false));

                    productoRepo.save(new Producto(catDestilados, "Whisky Johnnie Walker Black", new BigDecimal("35.00"), new BigDecimal("15.00"), 15, 4));
                    productoRepo.save(new Producto(catDestilados, "Tequila Don Julio Reposado", new BigDecimal("38.00"), new BigDecimal("16.00"), 12, 3));
                    productoRepo.save(new Producto(catDestilados, "Vodka Absolut con Red Bull", new BigDecimal("30.00"), new BigDecimal("12.00"), 18, 4));
                    // Producto con stock bajo para disparar el semaforo de alerta en inventario
                    productoRepo.save(new Producto(catDestilados, "Ron Cartavio Solera 12 Años", new BigDecimal("26.00"), new BigDecimal("10.00"), 2, 5));

                    productoRepo.save(new Producto(catPiqueos, "Tequeños con Guacamole (12 unid)", new BigDecimal("22.00"), new BigDecimal("8.00"), 30, 5));
                    productoRepo.save(new Producto(catPiqueos, "Alitas BBQ Jarana (8 piezas)", new BigDecimal("28.00"), new BigDecimal("11.00"), 25, 5));
                    productoRepo.save(new Producto(catPiqueos, "Salchipapa Clásica Jarana", new BigDecimal("20.00"), new BigDecimal("7.00"), 30, 5));
                }
            }

            // 4b. Migración para BD ya poblada: la columna estacion es nueva (NULL en filas antiguas).
            // Solo se asigna COCINA si nunca se definió, para no sobrescribir cambios manuales.
            categoriaRepo.findByNombre("Piqueos y Tapas")
                    .filter(c -> !c.isEstacionDefinida())
                    .ifPresent(c -> {
                        c.setEstacion("COCINA");
                        categoriaRepo.save(c);
                    });

            // 6. Sembrar Proveedores iniciales
            if (proveedorRepo.count() == 0) {
                proveedorRepo.save(new Proveedor("20100113610", "Unión de Cervecerías Peruanas Backus y Johnston S.A.A.", "01-311-3000", "pedidos@backus.pe", "Distribución Lima Centro"));
                proveedorRepo.save(new Proveedor("20549812341", "Distribuidora de Licores San Juan S.A.C.", "987-654-321", "ventas@licoresanjuan.pe", "Atención Mayorista"));
            }
        };
    }
}