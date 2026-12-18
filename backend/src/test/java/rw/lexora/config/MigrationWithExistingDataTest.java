package rw.lexora.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Migrations also run on databases that already hold data. Every other test starts from an empty database, which hid a
 * V48 that failed as soon as a payment existed (payments are append-only). This test migrates up to V47, records
 * payments the way an older version of the system would have, and then applies everything that came after.
 */
class MigrationWithExistingDataTest {

    @Test
    @SuppressWarnings("resource")
    void migrationsAfterV47SucceedOnADatabaseThatAlreadyHasPayments() throws Exception {
        try (var pg = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))) {
            pg.start();
            Flyway upTo47 = flyway(pg, "47");
            upTo47.migrate();
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) {
                // bare rows: the other tables they point at are not needed to prove the numbering of old payments
                s.execute("SET session_replication_role = replica");
                for (int i = 1; i <= 3; i++) {
                    s.execute("INSERT INTO payments (invoice_id, amount, method, paid_on, idempotency_key, recorded_by, recorded_at) VALUES "
                            + "(gen_random_uuid(), " + (1000 * i) + ", 'CASH', current_date, 'old-" + i + "', gen_random_uuid(), now() + interval '" + i + " minutes')");
                }
                s.execute("SET session_replication_role = DEFAULT");
            }
            flyway(pg, null).migrate();
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement s = c.createStatement()) {
                var rs = s.executeQuery("SELECT receipt_number FROM payments ORDER BY recorded_at");
                for (int i = 1; i <= 3; i++) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getString(1)).matches("REC-\\d{4}-000" + i);
                }
                // and the protection is back on afterwards
                assertThatThrownBy(() -> s.execute("UPDATE payments SET amount = 1")).isInstanceOf(SQLException.class).hasMessageContaining("append-only");
                assertThatThrownBy(() -> s.execute("DELETE FROM payments")).isInstanceOf(SQLException.class).hasMessageContaining("append-only");
            }
        }
    }

    private static Flyway flyway(PostgreSQLContainer pg, String target) {
        var cfg = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").outOfOrder(true);
        if (target != null) cfg.target(target);
        return cfg.load();
    }
}
