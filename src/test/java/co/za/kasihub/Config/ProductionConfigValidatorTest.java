package co.za.kasihub.Config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionConfigValidatorTest {

    private static MockEnvironment validProdEnvironment() {
        return new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://10.10.0.5:5432/kasi_hub?sslmode=require")
                .withProperty("spring.datasource.username", "kasihub_app")
                .withProperty("spring.datasource.password", "super-secret-db-pass")
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("kasihub.cors.allowed-origins", "https://kasi-hub.vercel.app")
                .withProperty("spring.mail.host", "smtp.resend.com")
                .withProperty("spring.mail.username", "resend")
                .withProperty("spring.mail.password", "re_secret_key")
                .withProperty("spring.mail.properties.mail.smtp.auth", "true")
                .withProperty("kasihub.mail.from", "noreply@kasihub.co.za");
    }

    @Test
    void validate_succeedsWithCompleteEnvironmentDrivenProductionConfig() {
        ProductionConfigValidator validator = new ProductionConfigValidator(validProdEnvironment());

        assertThatCode(validator::validate).doesNotThrowAnyException();
    }

    @Test
    void validate_acceptsCloudSqlUnixSocketJdbcUrl() {
        MockEnvironment env = validProdEnvironment();
        env.setProperty(
                "spring.datasource.url",
                "jdbc:postgresql:///kasi_hub?cloudSqlInstance=project:africa-south1:kasihub-pg&socketFactory=com.google.cloud.sql.postgres.SocketFactory"
        );

        ProductionConfigValidator validator = new ProductionConfigValidator(env);
        assertThatCode(validator::validate).doesNotThrowAnyException();
    }

    @Test
    void validate_failsClearlyWhenRequiredVariablesAreMissing() {
        MockEnvironment env = new MockEnvironment();
        ProductionConfigValidator validator = new ProductionConfigValidator(env);

        assertThatThrownBy(validator::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_URL")
                .hasMessageContaining("DB_USERNAME")
                .hasMessageContaining("DB_PASSWORD")
                .hasMessageContaining("CORS_ALLOWED_ORIGINS")
                .hasMessageContaining("MAIL_HOST")
                .hasMessageContaining("MAIL_FROM");
    }

    @Test
    void validate_rejectsLocalhostDefaultsAndUnsafeDdlInProduction() {
        MockEnvironment env = validProdEnvironment();
        env.setProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/kasi_hub");
        env.setProperty("spring.jpa.hibernate.ddl-auto", "update");
        env.setProperty("kasihub.cors.allowed-origins", "http://localhost:5173");
        env.setProperty("spring.mail.host", "localhost");
        env.setProperty("kasihub.mail.from", "noreply@kasihub.local");

        ProductionConfigValidator validator = new ProductionConfigValidator(env);

        assertThatThrownBy(validator::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_URL must not point to localhost")
                .hasMessageContaining("ddl-auto")
                .hasMessageContaining("https://")
                .hasMessageContaining("MAIL_HOST must not point to localhost")
                .hasMessageContaining(".local");
    }

    @Test
    void validate_rejectsTrailingSlashWildcardCorsAndInsecureCookieSettings() {
        MockEnvironment env = validProdEnvironment();
        env.setProperty("kasihub.cors.allowed-origins", "https://app.kasihub.co.za/,https://*.vercel.app");
        env.setProperty("kasihub.user.session.cookie-secure", "false");
        env.setProperty("kasihub.user.session.cookie-same-site", "InvalidMode");
        env.setProperty("kasihub.admin.session.cookie-secure", "false");

        ProductionConfigValidator validator = new ProductionConfigValidator(env);

        assertThatThrownBy(validator::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("trailing slash")
                .hasMessageContaining("wildcard")
                .hasMessageContaining("USER_SESSION_COOKIE_SECURE")
                .hasMessageContaining("USER_SESSION_COOKIE_SAME_SITE")
                .hasMessageContaining("ADMIN_SESSION_COOKIE_SECURE");
    }
}
