package com.percy.cursos.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Asegura que el constraint CHECK de PostgreSQL para reservations.status incluya PENDING_APPROVAL
 * en bases de datos creadas antes de añadir este estado (Hibernate ddl-auto=update no lo altera).
 */
@Component
@Order(1)
public class ReservationSchemaUpdater implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ReservationSchemaUpdater.class);
    private final JdbcTemplate jdbc;

    public ReservationSchemaUpdater(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbc.execute("ALTER TABLE reservations DROP CONSTRAINT IF EXISTS reservations_status_check");
            jdbc.execute("ALTER TABLE reservations ADD CONSTRAINT reservations_status_check "
                    + "CHECK (status IN ('PENDING_APPROVAL','CONFIRMED','PARTIAL_CHECKIN','COMPLETED_CHECKIN','CANCELLED','NO_SHOW'))");
        } catch (Exception ex) {
            log.debug("No se pudo actualizar reservations_status_check: {}", ex.getMessage());
        }

        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS whatsapp_contact_phone VARCHAR(15)");

        // Asegura columnas de horario de discoteca en bases de datos existentes
        try {
            jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS open_days VARCHAR(100) DEFAULT 'FRIDAY,SATURDAY'");
            jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS opening_time VARCHAR(5) DEFAULT '21:30'");
            jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS arrival_cutoff_time VARCHAR(5) DEFAULT '23:00'");
            jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS no_show_policy_text VARCHAR(250) DEFAULT 'Si no llegan hasta la hora límite, la mesa será liberada para otro cliente.'");
        } catch (Exception ex) {
            log.debug("No se pudieron asegurar columnas de horario en reservation_policies: {}", ex.getMessage());
        }
    }
}
