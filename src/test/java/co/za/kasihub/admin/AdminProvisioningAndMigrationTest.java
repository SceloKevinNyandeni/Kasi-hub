package co.za.kasihub.admin;

import co.za.kasihub.admin.dto.CreateAdminAccountRequestDto;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AdminProvisioningAndMigrationTest {

    @Test
    void bootstrapRunner_doesNothingWhenDisabledByDefault() {
        AdminAuthService authService = mock(AdminAuthService.class);
        AdminProvisioningRunner runner = new AdminProvisioningRunner(
                authService, false, "", "", "", "SUPER_ADMIN"
        );

        runner.run(new DefaultApplicationArguments());

        verifyNoInteractions(authService);
    }

    @Test
    void bootstrapRunner_failsIfEnabledWithoutRequiredCredentials() {
        AdminAuthService authService = mock(AdminAuthService.class);
        AdminProvisioningRunner runner = new AdminProvisioningRunner(
                authService, true, "admin@kasihub.co.za", "", "Admin Name", "SUPER_ADMIN"
        );

        assertThatThrownBy(() -> runner.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("KASIHUB_ADMIN_PASSWORD");
    }

    @Test
    void bootstrapRunner_provisionsOnceAndSkipsWhenAccountAlreadyExists() {
        AdminAuthService authService = mock(AdminAuthService.class);
        when(authService.existsByEmail("ops@kasihub.co.za")).thenReturn(false, true);

        AdminProvisioningRunner runner = new AdminProvisioningRunner(
                authService, true, "ops@kasihub.co.za", "VeryStrongPass#2026", "Ops Admin", "SUPER_ADMIN"
        );

        runner.run(new DefaultApplicationArguments());
        runner.run(new DefaultApplicationArguments());

        verify(authService, times(1)).provisionAdmin(any(CreateAdminAccountRequestDto.class));
    }

    @Test
    void adminAuthService_rejectsWeakAdminPasswords() {
        AdminAccountRepository accountRepo = mock(AdminAccountRepository.class);
        AdminSessionRepository sessionRepo = mock(AdminSessionRepository.class);
        AdminAuthService service = new AdminAuthService(
                accountRepo, sessionRepo, new BCryptPasswordEncoder(), 480
        );

        assertThatThrownBy(() -> service.provisionAdmin(new CreateAdminAccountRequestDto(
                "Short Pass Admin",
                "short@kasihub.co.za",
                "short123",
                AdminLevel.SUPER_ADMIN
        )))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 12 characters");
    }

    @Test
    void v3MigrationSql_createsIsolatedAdminAccountsAndSessionsTables() throws Exception {
        String url = "jdbc:h2:mem:flyway_v3_check;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        ClassPathResource migration = new ClassPathResource("db/migration/V3__create_admin_portal_tables.sql");
        assertThat(migration.exists()).isTrue();

        String pgSql = migration.getContentAsString(StandardCharsets.UTF_8);
        String h2Sql = pgSql
                .replace("UUID PRIMARY KEY DEFAULT gen_random_uuid()", "UUID DEFAULT gen_random_uuid() PRIMARY KEY")
                .replace("BOOLEAN      NOT NULL DEFAULT TRUE", "BOOLEAN DEFAULT TRUE NOT NULL")
                .replace("TIMESTAMPTZ  NOT NULL DEFAULT NOW()", "TIMESTAMP WITH TIME ZONE DEFAULT NOW() NOT NULL")
                .replace("TIMESTAMPTZ", "TIMESTAMP WITH TIME ZONE")
                .replace("CREATE INDEX IF NOT EXISTS idx_admin_accounts_email_lower\n    ON admin_accounts (LOWER(email));", "");

        try (Connection conn = DriverManager.getConnection(url, "sa", "");
             Statement st = conn.createStatement()) {
            st.execute(h2Sql);

            st.execute("""
                    INSERT INTO admin_accounts (full_name, email, password_hash, admin_level)
                    VALUES ('Test Admin', 'test.admin@kasihub.co.za', '$2a$10$hash', 'SUPER_ADMIN')
                    """);

            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM admin_accounts")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isEqualTo(1);
            }

            // Reject invalid admin level via CHECK constraint
            assertThatThrownBy(() -> st.execute("""
                    INSERT INTO admin_accounts (full_name, email, password_hash, admin_level)
                    VALUES ('Bad Level', 'bad@kasihub.co.za', '$2a$10$hash', 'USER')
                    """))
                    .isInstanceOf(Exception.class);
        }
    }
}
