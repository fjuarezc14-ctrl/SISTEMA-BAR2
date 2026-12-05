package com.percy.cursos.service;

import java.util.List;
import java.util.UUID;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.model.CashRegister;
import com.percy.cursos.model.DigitalPaymentChannel;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Pago;
import com.percy.cursos.model.PaymentMethodSetting;
import com.percy.cursos.model.Rol;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Venta;
import com.percy.cursos.repository.CashRegisterRepository;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.PaymentMethodSettingRepository;
import com.percy.cursos.repository.RolRepository;
import com.percy.cursos.repository.TurnoCajaRepository;
import com.percy.cursos.repository.VentaRepository;

/**
 * Siembra y migración idempotente del módulo Multicaja y de los canales de pago digital.
 * Se ejecuta en cada arranque (independiente de app.seed-users) y solo crea o completa lo que falta,
 * por lo que es seguro sobre bases existentes en PostgreSQL.
 */
@Service
public class CashRegisterBootstrapService {

    private static final Logger log = LoggerFactory.getLogger(CashRegisterBootstrapService.class);

    /** Caja a la que se migran turnos y ventas anteriores a Multicaja. */
    public static final String DEFAULT_REGISTER_CODE = "CAJA-01";
    public static final String DOOR_REGISTER_CODE = "CAJA-PUERTA";
    public static final String PERSONAL_REGISTER_CODE = "COBRO-DIRECTO";
    public static final String DIGITAL_REGISTER_CODE = "CAJA-DIGITAL";

    private record DefaultRegister(String code, String name, String location, boolean virtualChannel) {}

    private static final List<DefaultRegister> DEFAULT_REGISTERS = List.of(
            new DefaultRegister(DEFAULT_REGISTER_CODE, "Caja Principal", "Salón principal", false),
            new DefaultRegister("CAJA-02", "Caja Barra", "Barra", false),
            new DefaultRegister(DOOR_REGISTER_CODE, "Caja Puerta / Entradas", "Ingreso", false),
            new DefaultRegister(PERSONAL_REGISTER_CODE, "Cobros directos", "Turnos personales", true),
            new DefaultRegister(DIGITAL_REGISTER_CODE, "Canal Digital QR", "Kiosco QR (virtual)", true));

    private final CashRegisterRepository cashRegisterRepository;
    private final PaymentMethodSettingRepository paymentMethodSettingRepository;
    private final TurnoCajaRepository turnoCajaRepository;
    private final VentaRepository ventaRepository;
    private final MesaRepository mesaRepository;
    private final RolRepository rolRepository;
    private final EntityManager entityManager;

    public CashRegisterBootstrapService(
            CashRegisterRepository cashRegisterRepository,
            PaymentMethodSettingRepository paymentMethodSettingRepository,
            TurnoCajaRepository turnoCajaRepository,
            VentaRepository ventaRepository,
            MesaRepository mesaRepository,
            RolRepository rolRepository,
            EntityManager entityManager) {
        this.cashRegisterRepository = cashRegisterRepository;
        this.paymentMethodSettingRepository = paymentMethodSettingRepository;
        this.turnoCajaRepository = turnoCajaRepository;
        this.ventaRepository = ventaRepository;
        this.mesaRepository = mesaRepository;
        this.rolRepository = rolRepository;
        this.entityManager = entityManager;
    }

    /** Punto de entrada único invocado desde DataInitializer. */
    @Transactional
    public void run() {
        backfillNullVersions();
        ensureHostRole();
        ensureDefaultRegisters();
        backfillOpeningTolerance();
        ensurePaymentMethodSettings();
        migrateLegacyShiftsAndSales();
        ensureTableQrTokens();
    }

    // Inicializa version = 0 en filas preexistentes de PostgreSQL cuando se añaden columnas @Version
    private void backfillNullVersions() {
        for (String table : List.of("turnos_caja", "productos", "ticket_tiers", "usuarios")) {
            int updated = entityManager.createNativeQuery("UPDATE " + table + " SET version = 0 WHERE version IS NULL")
                    .executeUpdate();
            if (updated > 0) {
                log.info("event=version_backfilled table={} count={}", table, updated);
            }
        }
    }

    private void backfillOpeningTolerance() {
        int updated = entityManager.createQuery("""
                UPDATE CashRegister r SET r.openingTolerance = :tolerance
                WHERE r.openingTolerance IS NULL
                """)
                .setParameter("tolerance", CashRegister.DEFAULT_OPENING_TOLERANCE)
                .executeUpdate();
        if (updated > 0) {
            log.info("event=cash_opening_tolerance_backfilled count={}", updated);
        }
    }

    private void ensureHostRole() {
        if (!rolRepository.existsByNombre("ROLE_HOST")) {
            rolRepository.save(new Rol("ROLE_HOST", "Personal de recepción, reservas y control de puerta"));
            log.info("event=role_seeded name=ROLE_HOST");
        }
    }

    // 1. Cajas iniciales: solo se crean las que no existen (no pisa cambios del Administrador)
    private void ensureDefaultRegisters() {
        for (DefaultRegister def : DEFAULT_REGISTERS) {
            if (!cashRegisterRepository.existsByCode(def.code())) {
                cashRegisterRepository.save(new CashRegister(def.code(), def.name(), def.location(), def.virtualChannel()));
                log.info("event=cash_register_seeded code={}", def.code());
            }
        }
    }

    // 2. Una fila por canal digital (deshabilitada hasta que el Administrador cargue titular, teléfono y QR)
    private void ensurePaymentMethodSettings() {
        for (DigitalPaymentChannel channel : DigitalPaymentChannel.values()) {
            if (paymentMethodSettingRepository.findByChannel(channel).isEmpty()) {
                paymentMethodSettingRepository.save(new PaymentMethodSetting(channel));
                log.info("event=payment_method_seeded channel={}", channel);
            }
        }
    }

    // 3. Turnos y ventas previos a Multicaja se asignan a CAJA-01 (o al turno de sus pagos)
    private void migrateLegacyShiftsAndSales() {
        CashRegister defaultRegister = cashRegisterRepository.findByCode(DEFAULT_REGISTER_CODE)
                .orElseThrow(() -> new IllegalStateException("No existe la caja por defecto " + DEFAULT_REGISTER_CODE));

        int migratedShifts = turnoCajaRepository.assignRegisterWhereMissing(defaultRegister);
        if (migratedShifts > 0) {
            log.info("event=legacy_shifts_migrated count={} register={}", migratedShifts, DEFAULT_REGISTER_CODE);
        }

        List<Venta> legacySales = ventaRepository.findByTurnoCajaIsNull();
        for (Venta venta : legacySales) {
            TurnoCaja shift = venta.getPagos().stream()
                    .map(Pago::getTurnoCaja)
                    .filter(t -> t != null)
                    .findFirst()
                    .orElse(null);
            venta.setTurnoCaja(shift);
            CashRegister register = (shift != null && shift.getCashRegister() != null) ? shift.getCashRegister() : defaultRegister;
            venta.setCashRegister(register);
        }
        if (!legacySales.isEmpty()) {
            ventaRepository.saveAll(legacySales);
            log.info("event=legacy_sales_migrated count={}", legacySales.size());
        }
    }

    // 4. Asigna token QR único a mesas existentes que no lo tengan todavía
    private void ensureTableQrTokens() {
        List<Mesa> mesas = mesaRepository.findAll();
        int updated = 0;
        for (Mesa mesa : mesas) {
            if (mesa.getQrToken() == null || mesa.getQrToken().isBlank()) {
                mesa.setQrToken(UUID.randomUUID().toString());
                mesaRepository.save(mesa);
                updated++;
            }
        }
        if (updated > 0) {
            log.info("event=table_qr_tokens_backfilled count={}", updated);
        }
    }
}
