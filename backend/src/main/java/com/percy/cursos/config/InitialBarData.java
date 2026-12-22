package com.percy.cursos.config;

import com.percy.cursos.security.PinLookup;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.BarEventCreateRequest;
import com.percy.cursos.dto.BarEventCreateRequest.TierInput;
import com.percy.cursos.dto.IssueTicketsRequest;
import com.percy.cursos.dto.ItemCompraRequest;
import com.percy.cursos.dto.RegistrarCompraRequest;
import com.percy.cursos.model.Categoria;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.Proveedor;
import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.ReservationGuest;
import com.percy.cursos.model.ReservationPolicy;
import com.percy.cursos.model.ReservationZone;
import com.percy.cursos.model.Rol;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.BarEventRepository;
import com.percy.cursos.repository.CategoriaRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.ProveedorRepository;
import com.percy.cursos.repository.ReservationPolicyRepository;
import com.percy.cursos.repository.ReservationRepository;
import com.percy.cursos.repository.ReservationZoneRepository;
import com.percy.cursos.repository.RolRepository;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.CompraService;
import com.percy.cursos.service.EventAndTicketService;

@Service
public class InitialBarData {
    private static final String MAIN_ROOM = "Salón Principal";
    private static final String TERRACE = "Terraza";
    private static final String VIP = "Box VIP";
    private static final String COMPLIMENTARY_TIER = "Cortesía DJ";

    private final PinLookup pins;
    private final RolRepository roles;
    private final UsuarioRepository users;
    private final MesaRepository tables;
    private final CategoriaRepository categories;
    private final ProductoRepository products;
    private final ProveedorRepository suppliers;
    private final ReservationRepository reservations;
    private final ReservationZoneRepository reservationZones;
    private final ReservationPolicyRepository reservationPolicies;
    private final BarEventRepository events;
    private final CompraService purchases;
    private final EventAndTicketService tickets;
    private final PasswordEncoder encoder;
    private final Environment env;

    public InitialBarData(RolRepository roles, UsuarioRepository users, MesaRepository tables,
            CategoriaRepository categories, ProductoRepository products, ProveedorRepository suppliers,
            ReservationRepository reservations, ReservationZoneRepository reservationZones,
            ReservationPolicyRepository reservationPolicies, BarEventRepository events, CompraService purchases,
            EventAndTicketService tickets, PasswordEncoder encoder, Environment env, PinLookup pins) {
        this.pins = pins;
        this.roles = roles;
        this.users = users;
        this.tables = tables;
        this.categories = categories;
        this.products = products;
        this.suppliers = suppliers;
        this.reservations = reservations;
        this.reservationZones = reservationZones;
        this.reservationPolicies = reservationPolicies;
        this.events = events;
        this.purchases = purchases;
        this.tickets = tickets;
        this.encoder = encoder;
        this.env = env;
    }

    @Transactional
    public void seed(LocalDateTime now) {
        boolean firstStaff = users.count() == 0;
        boolean emptyRoom = tables.count() == 0;
        boolean emptyCatalog = categories.count() == 0 && products.count() == 0;
        boolean emptySuppliers = suppliers.count() == 0;
        boolean isProd = env.acceptsProfiles(Profiles.of("prod"));
        // En producción nunca se crean cuentas o escenarios de demostración, incluso si APP_SEED_DEMO=true
        boolean demoStaff = !isProd && env.getProperty("app.seed.demo-staff", Boolean.class, false);
        boolean demoScenario = demoStaff && firstStaff && emptyRoom && emptyCatalog && emptySuppliers
                && reservations.count() == 0 && events.count() == 0;
        boolean demoExtras = demoScenario && env.getProperty("app.seed.demo-extras", Boolean.class, true);

        seedRoles();
        seedReservationConfig();
        Usuario admin = firstStaff ? seedStaff(demoStaff) : null;
        List<Mesa> room = emptyRoom ? seedRoom() : List.of();
        List<Proveedor> vendors = (emptySuppliers && demoExtras) ? seedSuppliers() : List.of();
        if (emptyCatalog) {
            seedCatalog(demoExtras, admin, vendors);
        }
        if (demoExtras) {
            seedDoor(now, admin, room);
        }

        // Conserva la corrección de estación para instalaciones anteriores.
        categories.findByNombre("Piqueos y Tapas")
                .filter(category -> !category.isEstacionDefinida())
                .ifPresent(category -> category.setEstacion("COCINA"));
    }

    private void seedRoles() {
        addRole("ROLE_ADMIN", "Administrador general del bar");
        addRole("ROLE_MESERO", "Personal de salón y atención en mesas");
        addRole("ROLE_BARTENDER", "Personal de barra y despacho KDS");
        addRole("ROLE_HOST", "Recepción, reservas y control de puerta");
        addRole("ROLE_CAJERO", "Personal de caja y cobros");
    }

    private void addRole(String name, String description) {
        if (!roles.existsByNombre(name)) {
            roles.save(new Rol(name, description));
        }
    }

    private Usuario seedStaff(boolean demoStaff) {
        boolean isProd = env.acceptsProfiles(Profiles.of("prod"));
        String password = env.getProperty("app.seed.admin-password", isProd ? "" : "admin123");
        if (password.isBlank()) {
            throw new IllegalStateException("Defina APP_ADMIN_PASSWORD para crear el administrador inicial");
        }
        if (password.length() < 6) {
            throw new IllegalStateException("APP_ADMIN_PASSWORD debe tener al menos 6 caracteres");
        }
        String configuredPin = env.getProperty("app.seed.admin-pin", isProd ? "" : "1111");
        String adminPin = configuredPin.isBlank() ? null : configuredPin;
        if (adminPin != null && !adminPin.matches("[0-9]{4}")) {
            throw new IllegalStateException("APP_ADMIN_PIN debe tener exactamente 4 dígitos");
        }

        Usuario admin = users.save(new Usuario("Valeria Torres Salazar", "admin", encoder.encode(password),
                adminPin == null ? null : pins.digest(adminPin), "ROLE_ADMIN"));
        if (demoStaff) {
            addStaff("Carlos Huamán Rojas", "mesero1", "mesero123", "2222", "ROLE_MESERO", adminPin);
            addStaff("Lucía Quispe Castro", "mesero2", "mesero123", "2223", "ROLE_MESERO", adminPin);
            addStaff("Rodrigo Paredes León", "bartender1", "barra123", "3333", "ROLE_BARTENDER", adminPin);
            addStaff("Camila Rivas Mendoza", "host1", "host123", "5555", "ROLE_HOST", adminPin);
            if (env.getProperty("app.seed.demo-cashier", Boolean.class, true)) {
                addStaff("Ana Vega Romero", "cajero1", "caja123", "4444", "ROLE_CAJERO", adminPin);
            }
        }
        return admin;
    }

    private void addStaff(String name, String username, String password, String pin, String role, String adminPin) {
        users.save(new Usuario(name, username, encoder.encode(password), pins.digest(pin.equals(adminPin) ? "6666" : pin), role));
    }

    private void seedReservationConfig() {
        if (reservationPolicies.count() == 0) {
            reservationPolicies.save(new ReservationPolicy());
        }
        if (reservationZones.count() == 0) {
            reservationZones.saveAll(List.of(
                    new ReservationZone(MAIN_ROOM, "🍸", "Cerca a la barra y pista", BigDecimal.ZERO, false, 1),
                    new ReservationZone(TERRACE, "🌿", "Ambiente abierto y fresco", BigDecimal.ZERO, false, 2),
                    new ReservationZone(VIP, "✨", "Boxes privados y vista preferencial", new BigDecimal("350.00"), true, 3),
                    new ReservationZone("Catedral", "🏛️", "Salón privado para celebraciones y grupos grandes",
                            new BigDecimal("500.00"), true, 4)));
        }
    }

    private List<Mesa> seedRoom() {
        Mesa m1 = new Mesa(MAIN_ROOM + " 01", 4, "LIBRE");
        m1.setZoneName(MAIN_ROOM);
        m1.setCapacidadMaxima(6);
        Mesa m2 = new Mesa(MAIN_ROOM + " 02", 2, "LIBRE");
        m2.setZoneName(MAIN_ROOM);
        m2.setCapacidadMaxima(4);
        Mesa m3 = new Mesa(MAIN_ROOM + " 03", 6, "LIBRE");
        m3.setZoneName(MAIN_ROOM);
        m3.setCapacidadMaxima(10);
        Mesa m4 = new Mesa(MAIN_ROOM + " 04", 4, "LIBRE");
        m4.setZoneName(MAIN_ROOM);
        m4.setCapacidadMaxima(6);
        Mesa t1 = new Mesa(TERRACE + " 01", 4, "LIBRE");
        t1.setZoneName(TERRACE);
        t1.setCapacidadMaxima(6);
        Mesa t2 = new Mesa(TERRACE + " 02", 6, "LIBRE");
        t2.setZoneName(TERRACE);
        t2.setCapacidadMaxima(10);
        Mesa t3 = new Mesa(TERRACE + " 03", 2, "LIBRE");
        t3.setZoneName(TERRACE);
        t3.setCapacidadMaxima(4);
        Mesa v1 = new Mesa(VIP + " 01", 8, "LIBRE");
        v1.setZoneName(VIP);
        v1.setCapacidadMaxima(14);
        Mesa v2 = new Mesa(VIP + " 02", 6, "LIBRE");
        v2.setZoneName(VIP);
        v2.setCapacidadMaxima(12);
        return tables.saveAll(List.of(m1, m2, m3, m4, t1, t2, t3, v1, v2));
    }

    private List<Proveedor> seedSuppliers() {
        return suppliers.saveAll(List.of(
                new Proveedor("20600000048", "Costa Lima Distribución de Bebidas S.A.C.", "(01) 700-0101",
                        "pedidos@costalima.example", "Ventas mayoristas · Surquillo"),
                new Proveedor("20600000072", "Insumos Gastronómicos del Sur S.A.C.", "(01) 700-0102",
                        "pedidos@insumosdelsur.example", "Canal restaurantes · Chorrillos"),
                new Proveedor("20100113610", "Unión de Cervecerías Peruanas Backus y Johnston S.A.A.", "(01) 311-3000",
                        null, "Distribución Lima")));
    }

    private void seedCatalog(boolean demoScenario, Usuario admin, List<Proveedor> vendors) {
        Categoria beers = categories.save(new Categoria("Cervezas y RTD", "Cervezas y cócteles envasados", "BARRA"));
        Categoria cocktails = categories.save(new Categoria("Cócteles de Autor y Clásicos",
                "Pisco, ron y gin preparados en barra", "BARRA"));
        Categoria bottles = categories.save(new Categoria("Vinos, Espumantes y Botellas",
                "Vinos y destilados en botella", "BARRA"));
        Categoria kitchen = categories.save(new Categoria("Piqueos y Cocina", "Porciones de cocina para compartir", "COCINA"));
        Categoria alcoholFree = categories.save(new Categoria("Sin Alcohol y Mixers", "Aguas, gaseosas y mezcladores", "BARRA"));

        var beverageItems = seedProducts(beers, false, demoScenario, List.of(
                new StockItem("Cerveza Cusqueña Trigo 330 ml", "14.00", "5.20", 48, 12),
                new StockItem("Cerveza Pilsen Callao 330 ml", "12.00", "4.20", 72, 18),
                new StockItem("Cerveza Corona Extra 355 ml", "18.00", "7.30", 36, 12),
                new StockItem("Smirnoff Ice Original 275 ml", "18.00", "7.50", 24, 6),
                new StockItem("Cerveza Barbarian 174 IPA 330 ml", "21.00", "9.00", 0, 6)));
        seedProducts(cocktails, true, false, List.of(
                new StockItem("Chilcano clásico de quebranta", "26.00", "8.40", 42, 10),
                new StockItem("Pisco sour catedral", "36.00", "12.50", 28, 8),
                new StockItem("Gin tonic de pepino y romero", "34.00", "11.80", 22, 6),
                new StockItem("Mojito clásico", "29.00", "8.90", 30, 8),
                new StockItem("Chilcano de maracuyá y kion", "32.00", "10.30", 24, 6)));
        seedProducts(bottles, false, false, List.of(
                new StockItem("Tabernero Gran Tinto Malbec 750 ml", "85.00", "35.00", 9, 3),
                new StockItem("Riccadonna Asti 750 ml", "120.00", "55.00", 6, 2),
                new StockItem("Pisco Portón Quebranta 750 ml", "195.00", "96.00", 5, 2),
                new StockItem("Johnnie Walker Black Label 750 ml", "260.00", "128.00", 2, 3)));
        var kitchenItems = seedProducts(kitchen, true, demoScenario, List.of(
                new StockItem("Tequeños de queso con guacamole (6 und.)", "26.00", "8.80", 32, 8),
                new StockItem("Alitas acevichadas (8 piezas)", "37.00", "14.00", 28, 7),
                new StockItem("Salchipapa de la casa", "29.00", "10.50", 26, 7),
                new StockItem("Chicharrón de pollo con yucas", "35.00", "13.20", 24, 6)));
        seedProducts(alcoholFree, false, false, List.of(
                new StockItem("Agua San Luis sin gas 625 ml", "7.00", "2.20", 48, 12),
                new StockItem("Inca Kola 300 ml", "8.00", "2.80", 36, 10),
                new StockItem("Agua tónica Schweppes 300 ml", "10.00", "3.40", 5, 6),
                new StockItem("Red Bull Original 250 ml", "15.00", "6.80", 24, 8)));

        if (demoScenario) {
            registerPurchase(vendors.get(0), "F001-0001876", beverageItems, admin);
            registerPurchase(vendors.get(1), "F002-0000943", kitchenItems, admin);
        }
    }

    private record StockItem(String name, String salePrice, String cost, int stock, int minimum) {}

    private List<ItemCompraRequest> seedProducts(Categoria category, boolean prepared, boolean receiveStock,
            List<StockItem> items) {
        List<ItemCompraRequest> purchaseItems = new ArrayList<>();
        for (StockItem item : items) {
            BigDecimal cost = new BigDecimal(item.cost());
            Producto product = new Producto(category, item.name(), new BigDecimal(item.salePrice()), cost,
                    receiveStock ? 0 : item.stock(), item.minimum(), prepared);
            product.setDisponible(product.getStockActual() > 0);
            products.save(product);
            if (receiveStock && item.stock() > 0) {
                ItemCompraRequest line = new ItemCompraRequest();
                line.setProductoId(product.getId());
                line.setCantidad(item.stock());
                line.setCostoUnitario(cost);
                purchaseItems.add(line);
            }
        }
        return purchaseItems;
    }

    private void registerPurchase(Proveedor vendor, String invoice, List<ItemCompraRequest> items, Usuario admin) {
        RegistrarCompraRequest request = new RegistrarCompraRequest();
        request.setProveedorId(vendor.getId());
        request.setNumeroFactura(invoice);
        request.setItems(items);
        purchases.registrarCompra(request, admin);
    }

    private void seedDoor(LocalDateTime now, Usuario admin, List<Mesa> room) {
        var event = tickets.createEvent(new BarEventCreateRequest(
                "Noche de DJ y Coctelería", "DJ residente, coctelería de autor y piqueos para compartir.",
                now.toLocalDate(), LocalTime.of(20, 0), LocalTime.of(23, 59), 60, List.of(
                        new TierInput("General", new BigDecimal("30.00"), 40),
                        new TierInput("VIP", new BigDecimal("65.00"), 14),
                        new TierInput(COMPLIMENTARY_TIER, BigDecimal.ZERO, 6))));
        Integer courtesyId = event.tiers().stream().filter(tier -> COMPLIMENTARY_TIER.equals(tier.name()))
                .findFirst().orElseThrow().id();
        tickets.issueTickets(new IssueTicketsRequest(courtesyId, 1, "Daniela Alarcón", "00000001",
                null, null, null, false), admin, true);
        tickets.issueTickets(new IssueTicketsRequest(courtesyId, 1, "Joaquín Mendoza", "00000002",
                null, null, null, false), admin, true);

        reserve(reservationTime(now, 19, 30, 10), tableNamed(room, MAIN_ROOM + " 04"), MAIN_ROOM, "900000001",
                "Cumpleaños y piqueos para compartir.", "Mariana Flores", "Renato León", "Isabel Ríos", "Álvaro Soto");
        reserve(reservationTime(now, 20, 30, 20), tableNamed(room, TERRACE + " 02"), TERRACE, "900000002",
                "Mesa para seis con vista a la terraza.", "Andrea Ponce", "Bruno Arias", "Paola Chávez",
                "Nicolás Paz", "Sofía Núñez", "Luciano Castro");
        reserve(reservationTime(now, 21, 30, 30), null, VIP, "900000003",
                "Preferencia de box, mesa pendiente de asignación.", "Gabriela Ruiz", "Mateo Vargas");
    }

    private Mesa tableNamed(List<Mesa> room, String name) {
        return room.stream().filter(table -> name.equals(table.getNumeroMesa())).findFirst().orElseThrow();
    }

    private LocalDateTime reservationTime(LocalDateTime now, int hour, int minute, int noticeMinutes) {
        LocalDateTime preferred = now.toLocalDate().atTime(hour, minute);
        LocalDateTime minTime = now.plusMinutes(noticeMinutes).withSecond(0).withNano(0);
        if (!minTime.toLocalDate().equals(now.toLocalDate())) {
            return now.toLocalDate().atTime(23, 59);
        }
        return preferred.isBefore(minTime) ? minTime : preferred;
    }

    private void reserve(LocalDateTime time, Mesa table, String zone, String phone, String notes, String... guests) {
        Reservation reservation = new Reservation();
        reservation.setReservationDateTime(time);
        reservation.setMesa(table);
        reservation.setZonePreference(zone);
        reservation.setContactName(guests[0]);
        reservation.setContactPhone(phone);
        reservation.setNotes(notes);
        reservation.setPartySize(guests.length);
        for (int i = 0; i < guests.length; i++) {
            reservation.addGuest(new ReservationGuest(guests[i], null, i == 0));
        }
        reservations.save(reservation);
    }
}
