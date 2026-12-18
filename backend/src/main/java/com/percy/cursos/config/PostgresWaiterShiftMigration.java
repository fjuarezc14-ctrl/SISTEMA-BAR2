package com.percy.cursos.config;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.percy.cursos.model.WaiterShift;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "false", matchIfMissing = true)
class PostgresWaiterShiftMigration implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(PostgresWaiterShiftMigration.class);
    private static final String CONSTRAINT = "waiter_shifts_status_check";
    private static final Pattern ENUM_CHECK = Pattern.compile("status=ANYARRAY\\[('\\w+'(?:,'\\w+')*)\\]");
    private static final String READ_CHECK = """
            SELECT pg_get_expr(conbin, conrelid)
            FROM pg_constraint
            WHERE conrelid = to_regclass('waiter_shifts')
              AND conname = 'waiter_shifts_status_check'
              AND contype = 'c'
              AND convalidated
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    PostgresWaiterShiftMigration(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public void run(ApplicationArguments args) {
        String product = jdbc.execute((ConnectionCallback<String>) connection ->
                connection.getMetaData().getDatabaseProductName());
        if (!"PostgreSQL".equals(product)) return;

        transaction.executeWithoutResult(status -> updateCheck());
    }

    private void updateCheck() {
        // Serialize startup migrations before reading the catalog so a second instance skips the DDL.
        jdbc.execute("SELECT pg_advisory_xact_lock(7742026, 1)");
        List<String> allowed = Arrays.stream(WaiterShift.Status.values())
                .map(value -> "'" + value.name() + "'").toList();
        List<String> existing = jdbc.queryForList(READ_CHECK, String.class);
        Set<String> expected = Set.copyOf(allowed);
        if (existing.stream().anyMatch(check -> checkValues(check).equals(expected))) return;

        // PostgreSQL validates existing rows and rolls back the replacement if validation fails.
        String expression = "status::text = ANY (ARRAY[" + String.join(", ", allowed) + "])";
        jdbc.execute("""
                ALTER TABLE waiter_shifts
                    DROP CONSTRAINT IF EXISTS %s,
                    ADD CONSTRAINT %s CHECK (%s)
                """.formatted(CONSTRAINT, CONSTRAINT, expression));
        log.info("Updated PostgreSQL constraint {}", CONSTRAINT);
    }

    private static Set<String> checkValues(String expression) {
        // PostgreSQL deparses Hibernate's IN list as ANY, with casts on the column and literals.
        String normalized = expression.replaceAll("::(?:character varying|text)(?:\\[\\])?", "")
                .replaceAll("[()\\s]", "");
        var match = ENUM_CHECK.matcher(normalized);
        return match.matches() ? Arrays.stream(match.group(1).split(",")).collect(Collectors.toSet()) : Set.of();
    }
}
