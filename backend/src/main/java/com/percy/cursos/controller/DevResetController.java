package com.percy.cursos.controller;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Reinicio de datos operativos solo para entornos de desarrollo/demo (APP_SEED_DEMO=true).
 * Conserva usuarios, roles, cajas, configuraciones, zonas, mesas y catálogo.
 */
@RestController
@Profile("dev")
@RequestMapping("/api/v1/dev")
@PreAuthorize("hasRole('ADMIN')")
public class DevResetController {

    private static final Logger log = LoggerFactory.getLogger(DevResetController.class);

    private final JdbcTemplate jdbcTemplate;
    private final boolean demoEnabled;

    public DevResetController(
            JdbcTemplate jdbcTemplate,
            @Value("${app.seed.demo:false}") boolean demoEnabled) {
        this.jdbcTemplate = jdbcTemplate;
        this.demoEnabled = demoEnabled;
    }

    @GetMapping("/reset-enabled")
    public ResponseEntity<Map<String, Boolean>> isResetEnabled() {
        return ResponseEntity.ok(Map.of("enabled", demoEnabled));
    }

    @PostMapping("/reset-operations")
    @Transactional
    public ResponseEntity<Map<String, String>> resetOperations(Authentication authentication) {
        if (!demoEnabled) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "El reinicio de datos solo está habilitado en modo desarrollo/demo");
        }
        jdbcTemplate.execute(
                "TRUNCATE anulaciones, cash_audit_events, detalle_pedidos, detalle_ventas, "
                        + "issued_tickets, pagos, pedidos, qr_order_payments, reservation_guests, "
                        + "reservation_tables, reservations, table_sessions, turnos_caja, ventas, "
                        + "waiter_handovers, waiter_shifts RESTART IDENTITY");
        jdbcTemplate.execute("UPDATE mesas SET estado = 'LIBRE'");
        log.warn("event=dev_operations_reset actor={}", authentication != null ? authentication.getName() : "unknown");
        return ResponseEntity.ok(Map.of("message", "Registros operativos reiniciados correctamente."));
    }
}
