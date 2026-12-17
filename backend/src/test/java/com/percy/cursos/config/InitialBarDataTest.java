package com.percy.cursos.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.percy.cursos.model.BarEvent;
import com.percy.cursos.model.BarEventStatus;
import com.percy.cursos.model.Categoria;
import com.percy.cursos.model.Compra;
import com.percy.cursos.model.IssuedTicket;
import com.percy.cursos.model.IssuedTicketStatus;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.Proveedor;
import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.ReservationGuest;
import com.percy.cursos.model.ReservationStatus;
import com.percy.cursos.model.Rol;
import com.percy.cursos.model.TicketTier;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.BarEventRepository;
import com.percy.cursos.repository.CategoriaRepository;
import com.percy.cursos.repository.CompraRepository;
import com.percy.cursos.repository.IssuedTicketRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.ProveedorRepository;
import com.percy.cursos.repository.ReservationPolicyRepository;
import com.percy.cursos.repository.ReservationRepository;
import com.percy.cursos.repository.ReservationZoneRepository;
import com.percy.cursos.repository.RolRepository;
import com.percy.cursos.repository.TicketTierRepository;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.service.CompraService;
import com.percy.cursos.service.EventAndTicketService;

class InitialBarDataTest {
    private final RolRepository roles = mock(RolRepository.class);
    private final UsuarioRepository users = mock(UsuarioRepository.class);
    private final MesaRepository tables = mock(MesaRepository.class);
    private final CategoriaRepository categories = mock(CategoriaRepository.class);
    private final ProductoRepository products = mock(ProductoRepository.class);
    private final ProveedorRepository suppliers = mock(ProveedorRepository.class);
    private final ReservationRepository reservations = mock(ReservationRepository.class);
    private final ReservationZoneRepository reservationZones = mock(ReservationZoneRepository.class);
    private final ReservationPolicyRepository reservationPolicies = mock(ReservationPolicyRepository.class);
    private final BarEventRepository events = mock(BarEventRepository.class);
    private final CompraRepository invoices = mock(CompraRepository.class);
    private final TicketTierRepository tiers = mock(TicketTierRepository.class);
    private final IssuedTicketRepository issued = mock(IssuedTicketRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final MockEnvironment env = new MockEnvironment();
    private final HashMap<Integer, Producto> inventory = new HashMap<>();
    private final com.percy.cursos.security.PinLookup pins = new com.percy.cursos.security.PinLookup(
            java.util.Base64.getEncoder().encodeToString(new byte[32]));
    private final InitialBarData seed = new InitialBarData(roles, users, tables, categories, products, suppliers,
            reservations, reservationZones, reservationPolicies, events, new CompraService(invoices, suppliers, products, null),
            new EventAndTicketService(events, tiers, issued, null, null), encoder, env, pins);

    @BeforeEach
    void assignGeneratedIds() {
        var ids = new AtomicInteger();
        var vendors = new HashMap<Integer, Proveedor>();
        var eventTiers = new HashMap<Integer, TicketTier>();
        when(encoder.encode(anyString())).thenAnswer(call -> "encoded:" + call.getArgument(0));
        when(tables.saveAll(any())).thenAnswer(call -> call.getArgument(0));
        when(categories.save(any(Categoria.class))).thenAnswer(call -> call.getArgument(0));
        when(users.save(any(Usuario.class))).thenAnswer(call -> call.getArgument(0));
        when(suppliers.saveAll(any())).thenAnswer(call -> {
            List<Proveedor> suppliersToSave = call.getArgument(0);
            for (Proveedor supplier : suppliersToSave) {
                supplier.setId(ids.incrementAndGet());
                vendors.put(supplier.getId(), supplier);
            }
            return suppliersToSave;
        });
        when(suppliers.findForPurchase(anyInt())).thenAnswer(call -> Optional.ofNullable(vendors.get(call.getArgument(0))));
        when(products.save(any(Producto.class))).thenAnswer(call -> {
            Producto product = call.getArgument(0);
            if (product.getId() == null) product.setId(ids.incrementAndGet());
            inventory.put(product.getId(), product);
            return product;
        });
        when(products.findById(anyInt())).thenAnswer(call -> Optional.ofNullable(inventory.get(call.getArgument(0))));
        when(events.save(any(BarEvent.class))).thenAnswer(call -> {
            BarEvent event = call.getArgument(0);
            event.setId(ids.incrementAndGet());
            for (TicketTier tier : event.getTiers()) {
                tier.setId(ids.incrementAndGet());
                eventTiers.put(tier.getId(), tier);
            }
            return event;
        });
        when(tiers.findById(anyInt())).thenAnswer(call -> Optional.ofNullable(eventTiers.get(call.getArgument(0))));
        when(issued.save(any(IssuedTicket.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void emptyDatabaseGetsAnOperableDemoWithoutDuplicatingPurchasedStock() {
        env.setProperty("app.seed.demo-staff", "true");
        env.setProperty("app.seed.demo-cashier", "true");
        LocalDateTime now = LocalDateTime.of(2026, 12, 5, 23, 48);
        seed.seed(now);

        var staff = ArgumentCaptor.forClass(Usuario.class);
        verify(users, times(6)).save(staff.capture());
        assertEquals(List.of("admin", "mesero1", "mesero2", "bartender1", "host1", "cajero1"),
                staff.getAllValues().stream().map(Usuario::getUsername).toList());
        assertEquals(List.of("1111", "2222", "2223", "3333", "5555", "4444").stream().map(pins::digest).toList(),
                staff.getAllValues().stream().map(Usuario::getPinDigest).toList());
        assertEquals(22, inventory.size());
        assertEquals(2, inventory.values().stream().filter(p -> p.getStockActual() > 0
                && p.getStockActual() <= p.getStockMinimo()).count());
        assertEquals(1, inventory.values().stream().filter(p -> !p.getDisponible() && p.getStockActual() == 0).count());
        assertTrue(inventory.values().stream().allMatch(p -> p.getPrecioVenta().compareTo(p.getCostoReferencial()) > 0));
        assertEquals(9, inventory.values().stream().filter(Producto::getRequiresPreparation).count());

        var purchases = ArgumentCaptor.forClass(Compra.class);
        verify(invoices, times(2)).save(purchases.capture());
        for (Compra invoice : purchases.getAllValues()) {
            assertEquals(4, invoice.getDetalles().size());
            assertEquals(invoice.getTotalCompra(), invoice.getSubtotal().add(invoice.getIgv()));
            invoice.getDetalles().forEach(item -> {
                assertEquals(item.getCantidad(), item.getProducto().getStockActual());
                assertEquals(item.getCostoUnitario(), item.getProducto().getCostoReferencial());
                assertTrue(item.getProducto().getDisponible());
            });
        }

        var event = ArgumentCaptor.forClass(BarEvent.class);
        verify(events).save(event.capture());
        assertEquals(now.toLocalDate(), event.getValue().getEventDate());
        assertEquals(BarEventStatus.ACTIVE, event.getValue().getStatus());
        assertEquals(0, event.getValue().getCurrentAttendance());
        var entries = ArgumentCaptor.forClass(IssuedTicket.class);
        verify(issued, times(2)).save(entries.capture());
        assertTrue(entries.getAllValues().stream().allMatch(entry -> entry.getStatus() == IssuedTicketStatus.VALID
                && entry.getTier().getSoldCount() == 2 && entry.getVenta() == null));

        var bookings = ArgumentCaptor.forClass(Reservation.class);
        verify(reservations, times(3)).save(bookings.capture());
        assertEquals(2, bookings.getAllValues().stream().filter(booking -> booking.getMesa() != null).count());
        for (Reservation booking : bookings.getAllValues()) {
            assertEquals(ReservationStatus.CONFIRMED, booking.getStatus());
            assertEquals(now.toLocalDate(), booking.getReservationDateTime().toLocalDate());
            assertFalse(booking.getReservationDateTime().isBefore(now));
            assertEquals(booking.getPartySize(), booking.getGuests().size());
            assertEquals(1, booking.getGuests().stream().filter(ReservationGuest::isHost).count());
            if (booking.getMesa() != null) {
                assertEquals("LIBRE", booking.getMesa().getEstado());
                assertTrue(booking.getMesa().getCapacidad() >= booking.getPartySize());
            }
        }
    }

    @Test
    void respectsConfiguredAdminPinAndOptionalCashier() {
        env.setProperty("app.seed.demo-staff", "true");
        env.setProperty("app.seed.admin-password", "personalizada");
        env.setProperty("app.seed.admin-pin", "2222");
        seed.seed(LocalDateTime.of(2026, 12, 5, 12, 0));

        var staff = ArgumentCaptor.forClass(Usuario.class);
        verify(users, times(5)).save(staff.capture());
        Usuario admin = staff.getAllValues().getFirst();
        assertEquals("encoded:personalizada", admin.getPassword());
        assertEquals(pins.digest("2222"), admin.getPinDigest());
        assertEquals(5, staff.getAllValues().stream().map(Usuario::getPinDigest).distinct().count());
        assertFalse(staff.getAllValues().stream().anyMatch(user -> "cajero1".equals(user.getUsername())));
    }

    @Test
    void disabledDemoOnlySeedsAdminAndBaseCatalog() {
        env.setProperty("app.seed.demo-staff", "false");
        seed.seed(LocalDateTime.of(2026, 12, 5, 12, 0));

        verify(users).save(argThat(user -> "admin".equals(user.getUsername())));
        assertEquals(22, inventory.size());
        assertEquals(21, inventory.values().stream().filter(p -> p.getDisponible()).count());
        verifyNoInteractions(invoices, reservations, events, issued);
    }

    @Test
    void existingScenarioKeepsItsDataAndCanAddMissingHostRole() {
        when(users.count()).thenReturn(5L);
        when(tables.count()).thenReturn(9L);
        when(categories.count()).thenReturn(5L);
        when(suppliers.count()).thenReturn(3L);
        Set<String> roleNames = new HashSet<>(List.of("ROLE_ADMIN", "ROLE_MESERO", "ROLE_BARTENDER", "ROLE_CAJERO"));
        when(roles.existsByNombre(anyString())).thenAnswer(call -> roleNames.contains(call.getArgument(0)));
        when(roles.save(any(Rol.class))).thenAnswer(call -> {
            Rol role = call.getArgument(0);
            roleNames.add(role.getNombre());
            return role;
        });
        var oldCategory = new Categoria("Piqueos y Tapas", "", null);
        when(categories.findByNombre("Piqueos y Tapas")).thenReturn(Optional.of(oldCategory));
        var now = LocalDateTime.of(2026, 12, 5, 12, 0);
        seed.seed(now);
        seed.seed(now.plusDays(1));

        verify(roles).save(argThat(role -> "ROLE_HOST".equals(role.getNombre())));
        assertEquals("COCINA", oldCategory.getEstacion());
        verify(users, never()).save(any());
        verifyNoInteractions(invoices, reservations, events, issued);
    }

    @Test
    void prodProfileNeverSeedsDemoUsersEvenIfFlagIsTrue() {
        env.setActiveProfiles("prod");
        env.setProperty("app.seed.demo-staff", "true");
        env.setProperty("app.seed.demo-cashier", "true");
        env.setProperty("app.seed.admin-password", "ClaveSegura123");
        env.setProperty("app.seed.admin-pin", "9876");

        seed.seed(LocalDateTime.of(2026, 12, 5, 12, 0));

        verify(users, times(1)).save(argThat(user -> "admin".equals(user.getUsername())));
        verifyNoInteractions(invoices, reservations, events, issued);
    }
}
