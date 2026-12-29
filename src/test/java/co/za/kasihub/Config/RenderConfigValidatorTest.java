package co.za.kasihub.Config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RenderConfigValidatorTest {

    private static MockEnvironment validRenderEnvironment() {
        return new MockEnvironment()
                .withProperty(
                        "spring.datasource.url",
                        "jdbc:postgresql://ep-cool-forest-123456-pooler.eu-central-1.aws.neon.tech/kasihub?sslmode=require&prepareThreshold=0"
                )
                .withProperty(
                        "spring.flyway.url",
                        "jdbc:postgresql://ep-cool-forest-123456.eu-central-1.aws.neon.tech/kasihub?sslmode=require"
                )
                .withProperty("spring.datasource.username", "kasihub_app")
                .withProperty("spring.datasource.password", "super-secret-neon-pass")
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("kasihub.cors.allowed-origins", "https://kasi-hub.pages.dev")
                .withProperty("kasihub.mail.provider", "brevo")
                .withProperty("kasihub.mail.api.key", "xkeysib-test-secret-key")
                .withProperty("kasihub.mail.from", "noreply@kasihub.co.za");
    }

    @Test
    void validate_succeedsWithNeonPooledAppUrlDirectFlywayUrlAndBrevoApi() {
        RenderConfigValidator validator = new RenderConfigValidator(validRenderEnvironment());

        assertThatCode(validator::validate).doesNotThrowAnyException();
    }

    @Test
    void validate_succeedsWithResendApiAndDirectNeonUrl() {
        MockEnvironment env = validRenderEnvironment();
        env.setProperty(
                "spring.datasource.url",
                "jdbc:postgresql://ep-cool-forest-123456.eu-central-1.aws.neon.tech/kasihub?sslmode=verify-full"
        );
        env.setProperty("kasihub.mail.provider", "resend");
        env.setProperty("kasihub.mail.api.key", "re_test_secret_key");

        RenderConfigValidator validator = new RenderConfigValidator(env);
        assertThatCode(validator::validate).doesNotThrowAnyException();
    }

    @Test
    void validate_succeedsWithDisabledDemoEmailAndNoApiKeyOrMailFrom() {
        MockEnvironment env = new MockEnvironment()
                .withProperty(
                        "spring.datasource.url",
                        "jdbc:postgresql://ep-cool-forest-123456-pooler.eu-central-1.aws.neon.tech/kasihub?sslmode=require&prepareThreshold=0"
                )
                .withProperty(
                        "spring.flyway.url",
                        "jdbc:postgresql://ep-cool-forest-123456.eu-central-1.aws.neon.tech/kasihub?sslmode=require"
                )
                .withProperty("spring.datasource.username", "kasihub_app")
                .withProperty("spring.datasource.password", "super-secret-neon-pass")
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("kasihub.cors.allowed-origins", "https://kasi-hub.pages.dev")
                .withProperty("kasihub.mail.provider", "disabled");

        RenderConfigValidator validator = new RenderConfigValidator(env);
        assertThatCode(validator::validate).doesNotThrowAnyException();
    }

    @Test
    void validate_failsClearlyWhenRequiredVariablesAreMissing() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("kasihub.mail.provider", "brevo");
        RenderConfigValidator validator = new RenderConfigValidator(env);

        assertThatThrownBy(validator::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_URL")
                .hasMessageContaining("DB_USERNAME")
                .hasMessageContaining("DB_PASSWORD")
                .hasMessageContaining("CORS_ALLOWED_ORIGINS")
                .hasMessageContaining("EMAIL_API_KEY")
                .hasMessageContaining("MAIL_FROM");
    }

    @Test
    void validate_rejectsNeonPoolerWithoutPrepareThresholdZeroAndPoolerForFlyway() {
        MockEnvironment env = validRenderEnvironment();
        env.setProperty(
                "spring.datasource.url",
                "jdbc:postgresql://ep-cool-forest-123456-pooler.eu-central-1.aws.neon.tech/kasihub?sslmode=require"
        );
        env.setProperty(
                "spring.flyway.url",
                "jdbc:postgresql://ep-cool-forest-123456-pooler.eu-central-1.aws.neon.tech/kasihub?sslmode=require&prepareThreshold=0"
        );

        RenderConfigValidator validator = new RenderConfigValidator(env);

        assertThatThrownBy(validator::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("prepareThreshold=0")
                .hasMessageContaining("FLYWAY_DB_URL");
    }

    @Test
    void validate_rejectsMissingTlsLocalhostUnsafeDdlAndInsecureCookies() {
        MockEnvironment env = validRenderEnvironment();
        env.setProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/kasihub");
        env.setProperty("spring.flyway.url", "jdbc:postgresql://ep-direct.neon.tech/kasihub");
        env.setProperty("spring.jpa.hibernate.ddl-auto", "update");
        env.setProperty("kasihub.cors.allowed-origins", "http://localhost:5173,https://*.pages.dev/");
        env.setProperty("kasihub.user.session.cookie-secure", "false");
        env.setProperty("kasihub.admin.session.cookie-same-site", "Invalid");
        env.setProperty("kasihub.mail.from", "noreply@kasihub.local");

        RenderConfigValidator validator = new RenderConfigValidator(env);

        assertThatThrownBy(validator::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must not point to localhost")
                .hasMessageContaining("must enforce TLS")
                .hasMessageContaining("ddl-auto")
                .hasMessageContaining("https://")
                .hasMessageContaining("wildcard")
                .hasMessageContaining("USER_SESSION_COOKIE_SECURE")
                .hasMessageContaining("ADMIN_SESSION_COOKIE_SAME_SITE")
                .hasMessageContaining(".local");
    }

    @Test
    void validate_rejectsUnsupportedEmailProviderAndInsecureApiUrlOverride() {
        MockEnvironment env = validRenderEnvironment();
        env.setProperty("kasihub.mail.provider", "unknown-mail");
        RenderConfigValidator validator = new RenderConfigValidator(env);

        assertThatThrownBy(validator::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EMAIL_PROVIDER");

        MockEnvironment env2 = validRenderEnvironment();
        env2.setProperty("kasihub.mail.api.url", "http://insecure.example.com/send");
        RenderConfigValidator validator2 = new RenderConfigValidator(env2);

        assertThatThrownBy(validator2::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EMAIL_API_URL must use https://");
    }
}
