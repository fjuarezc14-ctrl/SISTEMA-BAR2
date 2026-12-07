package com.percy.cursos.config;

import com.percy.cursos.security.PinLookup;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(0)
public class LegacyPinMigration implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PinLookup pins;

    public LegacyPinMigration(JdbcTemplate jdbc, PinLookup pins) {
        this.jdbc = jdbc;
        this.pins = pins;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        var rows = jdbc.query("select id, pin from usuarios where pin is not null order by id for update",
                (rs, i) -> new LegacyPin(rs.getInt(1), rs.getString(2)));
        for (LegacyPin row : rows) {
            jdbc.update("update usuarios set pin_digest = ?, pin = null where id = ?", pins.digest(row.pin()), row.id());
        }
    }

    private record LegacyPin(int id, String pin) {}
}
