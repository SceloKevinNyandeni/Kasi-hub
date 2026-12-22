package co.za.kasihub.passwordreset;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the Flyway V2 migration SQL syntax, constraints, foreign keys, and indexes
 * against H2 running in PostgreSQL compatibility mode.
 */
class FlywayPasswordResetMigrationTest {

    @Test
    void v2MigrationSql_createsPasswordResetRequestsTableWithConstraintsAndIndexes() throws Exception {
        String url = "jdbc:h2:mem:flyway_v2_check;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";

        ClassPathResource migration = new ClassPathResource(
                "db/migration/V2__create_password_reset_requests_table.sql"
        );
        assertThat(migration.exists()).isTrue();
        String pgSql = migration.getContentAsString(StandardCharsets.UTF_8);

        // Normalize PostgreSQL-only column clause ordering / TIMESTAMPTZ shorthand for H2 execution
        String h2Sql = pgSql
                .replace("UUID PRIMARY KEY DEFAULT gen_random_uuid()", "UUID DEFAULT gen_random_uuid() PRIMARY KEY")
                .replace("INTEGER      NOT NULL DEFAULT 0", "INTEGER DEFAULT 0 NOT NULL")
                .replace("TIMESTAMPTZ  NOT NULL DEFAULT NOW()", "TIMESTAMP WITH TIME ZONE DEFAULT NOW() NOT NULL")
                .replace("TIMESTAMPTZ", "TIMESTAMP WITH TIME ZONE");

        try (Connection conn = DriverManager.getConnection(url, "sa", "");
             Statement st = conn.createStatement()) {

            // Provide existing users table (H2 PostgreSQL mode natively supports gen_random_uuid())
            st.execute("""
                    CREATE TABLE IF NOT EXISTS users (
                        user_id UUID PRIMARY KEY,
                        email VARCHAR(150) NOT NULL UNIQUE
                    )
                    """);

            // Execute V2 migration DDL statements
            st.execute(h2Sql);

            // Insert a valid user and a valid password_reset_requests row
            st.execute("INSERT INTO users (user_id, email) VALUES ('11111111-1111-1111-1111-111111111111', 'test@kasihub.co.za')");
            st.execute("""
                    INSERT INTO password_reset_requests (user_id, verification_code_hash, expires_at)
                    VALUES ('11111111-1111-1111-1111-111111111111', '$2a$10$dummyhash', CURRENT_TIMESTAMP)
                    """);

            try (ResultSet rs = st.executeQuery("SELECT COUNT(*), MIN(attempt_count) FROM password_reset_requests")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isEqualTo(1);
                assertThat(rs.getInt(2)).isEqualTo(0);
            }

            // Enforce CHECK constraint (attempt_count >= 0)
            assertThatThrownBy(() -> st.execute("""
                    INSERT INTO password_reset_requests (user_id, verification_code_hash, expires_at, attempt_count)
                    VALUES ('11111111-1111-1111-1111-111111111111', '$2a$10$dummyhash', CURRENT_TIMESTAMP, -1)
                    """))
                    .isInstanceOf(Exception.class);
        }
    }
}
