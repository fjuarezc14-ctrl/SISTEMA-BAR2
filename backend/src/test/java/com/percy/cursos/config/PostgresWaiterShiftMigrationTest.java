package com.percy.cursos.config;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import com.percy.cursos.model.WaiterShift;

class PostgresWaiterShiftMigrationTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final SimpleTransactionStatus transaction = new SimpleTransactionStatus();
    private final PostgresWaiterShiftMigration migration = new PostgresWaiterShiftMigration(jdbc, manager);
    private final DatabaseMetaData metadata = mock(DatabaseMetaData.class);

    @BeforeEach
    void setUp() throws Exception {
        Connection connection = mock(Connection.class);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(jdbc.execute(org.mockito.ArgumentMatchers.<ConnectionCallback<String>>any()))
                .thenAnswer(call -> call.<ConnectionCallback<String>>getArgument(0).doInConnection(connection));
        when(manager.getTransaction(any(TransactionDefinition.class))).thenReturn(transaction);
    }

    @Test
    void skipsOtherDatabaseEngines() throws Exception {
        when(metadata.getDatabaseProductName()).thenReturn("H2");
        migration.run(null);

        verify(manager, never()).getTransaction(any());
        verify(jdbc, never()).execute(anyString());
    }

    @Test
    void replacesLegacyCheckWithAllEnumValuesInOneTransaction() {
        when(jdbc.queryForList(anyString(), eq(String.class)))
                .thenReturn(List.of("((status)::text = ANY (ARRAY['OPEN'::text, 'PENDING_HANDOVER'::text, "
                        + "'HANDED_OVER'::text, 'FORCE_CLOSED'::text]))"));
        migration.run(null);

        String allowed = Arrays.stream(WaiterShift.Status.values()).map(value -> "'" + value.name() + "'")
                .collect(Collectors.joining(", "));
        var order = inOrder(manager, jdbc);
        order.verify(manager).getTransaction(any());
        order.verify(jdbc).execute(contains("pg_advisory_xact_lock"));
        order.verify(jdbc).queryForList(contains("to_regclass('waiter_shifts')"), eq(String.class));
        order.verify(jdbc).execute("""
                ALTER TABLE waiter_shifts
                    DROP CONSTRAINT IF EXISTS waiter_shifts_status_check,
                    ADD CONSTRAINT waiter_shifts_status_check CHECK (status::text = ANY (ARRAY[%s]))
                """.formatted(allowed));
        order.verify(manager).commit(transaction);
    }

    @Test
    void skipsDdlWhenPostgresAlreadyAcceptsAllValues() {
        String literals = Arrays.stream(WaiterShift.Status.values()).map(Enum::name).sorted()
                .map(name -> "'" + name + "'::character varying").collect(Collectors.joining(", "));
        when(jdbc.queryForList(anyString(), eq(String.class)))
                .thenReturn(List.of("((status)::text = ANY ((ARRAY[" + literals + "])::text[]))"));
        migration.run(null);

        verify(jdbc, never()).execute(contains("ALTER TABLE"));
        verify(manager).commit(transaction);
    }

    @Test
    void rollsBackWhenExistingDataCannotBeValidated() {
        when(jdbc.queryForList(anyString(), eq(String.class))).thenReturn(List.of());
        doThrow(new DataIntegrityViolationException("invalid data")).when(jdbc).execute(contains("ALTER TABLE"));

        assertThrows(DataIntegrityViolationException.class, () -> migration.run(null));
        verify(manager).rollback(transaction);
        verify(manager, never()).commit(transaction);
    }
}
