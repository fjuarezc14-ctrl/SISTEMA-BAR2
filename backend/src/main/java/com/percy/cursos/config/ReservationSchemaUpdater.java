package com.percy.cursos.config;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Amplía instalaciones existentes sin sustituir reservas, usuarios ni zonas. */
@Component
@Order(-1)
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "false", matchIfMissing = true)
public class ReservationSchemaUpdater implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    public ReservationSchemaUpdater(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void run(ApplicationArguments args) {
        jdbc.execute("ALTER TABLE reservations DROP CONSTRAINT IF EXISTS reservations_status_check");
        jdbc.execute("ALTER TABLE reservations ADD CONSTRAINT reservations_status_check "
                + "CHECK (status IN ('PENDING_PAYMENT','EXPIRED','PENDING_APPROVAL','CONFIRMED',"
                + "'PARTIAL_CHECKIN','COMPLETED_CHECKIN','CANCELLED','NO_SHOW'))");
        jdbc.execute("ALTER TABLE reservation_zones ADD COLUMN IF NOT EXISTS payment_mode VARCHAR(24) DEFAULT 'NONE' NOT NULL");
        jdbc.execute("ALTER TABLE reservation_zones ADD COLUMN IF NOT EXISTS deposit_type VARCHAR(24) DEFAULT 'FIXED' NOT NULL");
        jdbc.execute("ALTER TABLE reservation_zones ADD COLUMN IF NOT EXISTS deposit_value NUMERIC(10,2) DEFAULT 0 NOT NULL");
        jdbc.execute("ALTER TABLE reservation_zones ADD COLUMN IF NOT EXISTS table_price NUMERIC(10,2) DEFAULT 0 NOT NULL");
        jdbc.execute("ALTER TABLE reservation_zones ADD COLUMN IF NOT EXISTS payment_kind VARCHAR(24) DEFAULT 'CONSUMABLE' NOT NULL");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS booking_cutoff_time VARCHAR(5)");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS payment_hold_minutes INTEGER DEFAULT 15 NOT NULL");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS refund_deadline_hours INTEGER DEFAULT 0 NOT NULL");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS door_tolerance_minutes INTEGER DEFAULT 30 NOT NULL");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS amount_due NUMERIC(10,2) DEFAULT 0 NOT NULL");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS amount_paid NUMERIC(10,2) DEFAULT 0 NOT NULL");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS checkout_amount NUMERIC(10,2) DEFAULT 0 NOT NULL");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS credit_used NUMERIC(10,2) DEFAULT 0 NOT NULL");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS payment_kind VARCHAR(24)");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS payment_status VARCHAR(24) DEFAULT 'NONE' NOT NULL");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS payment_reference VARCHAR(80)");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS payment_id VARCHAR(100)");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS paid_at TIMESTAMP");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS payment_expires_at TIMESTAMP");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS refund_deadline_hours INTEGER DEFAULT 0 NOT NULL");
        jdbc.execute("ALTER TABLE pedidos ADD COLUMN IF NOT EXISTS reserved_credit NUMERIC(10,2)");
        jdbc.execute("ALTER TABLE ventas ADD COLUMN IF NOT EXISTS reservation_credit NUMERIC(10,2) DEFAULT 0 NOT NULL");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS receipt_path VARCHAR(60)");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS receipt_uploaded_at TIMESTAMP");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS payment_channel VARCHAR(12)");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS payment_rejection VARCHAR(160)");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS reviewed_by VARCHAR(100)");
        jdbc.execute("ALTER TABLE reservations ADD COLUMN IF NOT EXISTS refund_operation VARCHAR(100)");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS bank_name VARCHAR(60)");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS account_holder VARCHAR(100)");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS bank_account VARCHAR(30)");
        jdbc.execute("ALTER TABLE payment_method_settings ADD COLUMN IF NOT EXISTS reservations_enabled BOOLEAN DEFAULT FALSE NOT NULL");
        jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS reservation_reference_idx ON reservations(payment_reference)");
        jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS reservation_payment_idx ON reservations(payment_id)");
        jdbc.execute("CREATE INDEX IF NOT EXISTS reservation_expiry_idx ON reservations(status, payment_expires_at)");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS whatsapp_contact_phone VARCHAR(15)");

        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS open_days VARCHAR(100) DEFAULT 'FRIDAY,SATURDAY'");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS opening_time VARCHAR(5) DEFAULT '21:30'");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS arrival_cutoff_time VARCHAR(5) DEFAULT '23:00'");
        jdbc.execute("ALTER TABLE reservation_policies ADD COLUMN IF NOT EXISTS no_show_policy_text VARCHAR(250) DEFAULT 'Si no llegan hasta la hora límite, la mesa será liberada para otro cliente.'");
    }
}
