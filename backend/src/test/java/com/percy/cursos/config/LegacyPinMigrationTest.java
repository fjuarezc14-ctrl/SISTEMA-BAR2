package com.percy.cursos.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.sql.ResultSet;
import java.util.Base64;
import java.util.List;
import com.percy.cursos.security.PinLookup;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class LegacyPinMigrationTest {
    private final PinLookup pins = new PinLookup(Base64.getEncoder().encodeToString(new byte[32]));

    @Test
    void existingPinBecomesTheSameLookupValueAsANewPin() throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var row = mock(ResultSet.class);
        when(row.getInt(1)).thenReturn(7);
        when(row.getString(2)).thenReturn("0123");
        when(jdbc.query(anyString(), any(RowMapper.class))).thenAnswer(call -> {
            RowMapper<?> mapper = call.getArgument(1);
            return List.of(mapper.mapRow(row, 0));
        }).thenReturn(List.of());
        var migration = new LegacyPinMigration(jdbc, pins);
        migration.run(null);
        migration.run(null);
        verify(jdbc, times(1)).update("update usuarios set pin_digest = ?, pin = null where id = ?", pins.digest("0123"), 7);
        assertNotEquals("0123", pins.digest("0123"));
        assertNotEquals(pins.digest("0123"), pins.digest("1230"));
        assertThrows(IllegalArgumentException.class, () -> pins.digest(pins.digest("0123")));
    }
}
