package co.za.kasihub.Config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Fail-fast configuration guardrail active only under the {@code render} Spring profile
 * (Render Free + Neon Free pilot). Preserves the exact security posture of {@link ProductionConfigValidator}
 * while enforcing Neon TLS/pooling safety and Render's HTTPS email API requirement.
 */
@Component
@Profile("render")
public class RenderConfigValidator {

    private static final Logger log = LoggerFactory.getLogger(RenderConfigValidator.class);

    private final Environment environment;

    public RenderConfigValidator(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    public void validate() {
        List<String> errors = new ArrayList<>();

        String dbUrl = requireNonBlank("spring.datasource.url", "DB_URL", errors);
        requireNonBlank("spring.datasource.username", "DB_USERNAME", errors);
        requireNonBlank("spring.datasource.password", "DB_PASSWORD", errors);

        if (dbUrl != null) {
            validateDatabaseUrl(dbUrl, "DB_URL", true, errors);
        }

        String flywayUrl = getPropertySafely("spring.flyway.url");
        boolean flywayEnabled = Boolean.parseBoolean(environment.getProperty("spring.flyway.enabled", "true"));
        if (flywayEnabled && StringUtils.hasText(flywayUrl)) {
            String trimmedFlywayUrl = flywayUrl.trim();
            if (dbUrl == null || !trimmedFlywayUrl.equals(dbUrl)) {
                validateDatabaseUrl(trimmedFlywayUrl, "FLYWAY_DB_URL", false, errors);
            }
            if (trimmedFlywayUrl.toLowerCase(Locale.ROOT).contains("-pooler.")) {
                errors.add("FLYWAY_DB_URL must use Neon's direct (non-pooler) endpoint so Flyway advisory locks and DDL execute safely.");
            }
        }

        String ddlAuto = environment.getProperty("spring.jpa.hibernate.ddl-auto", "");
        if ("update".equalsIgnoreCase(ddlAuto) || "create".equalsIgnoreCase(ddlAuto) || "create-drop".equalsIgnoreCase(ddlAuto)) {
            errors.add("spring.jpa.hibernate.ddl-auto must not be '" + ddlAuto + "' in render profile; use 'validate'.");
        }

        String corsOrigins = requireNonBlank("kasihub.cors.allowed-origins", "CORS_ALLOWED_ORIGINS", errors);
        if (corsOrigins != null) {
            List<String> origins = Arrays.stream(corsOrigins.split(","))
                    .map(String::trim)
                    .filter(StringUtils::hasText)
                    .toList();
            if (origins.isEmpty()) {
                errors.add("CORS_ALLOWED_ORIGINS must contain at least one explicit HTTPS origin.");
            }
            for (String origin : origins) {
                String lowerOrigin = origin.toLowerCase(Locale.ROOT);
                if ("*".equals(origin) || origin.contains("*")) {
                    errors.add("CORS_ALLOWED_ORIGINS must not contain wildcard '*'.");
                } else if (!lowerOrigin.startsWith("https://")) {
                    errors.add("CORS_ALLOWED_ORIGINS entry '" + origin + "' must use https:// in render profile.");
                } else if (origin.endsWith("/")) {
                    errors.add("CORS_ALLOWED_ORIGINS entry '" + origin + "' must not have a trailing slash.");
                } else if (containsLocalHost(lowerOrigin)) {
                    errors.add("CORS_ALLOWED_ORIGINS entry '" + origin + "' must not reference localhost in render profile.");
                }
            }
        }

        validateCookieSecurity("kasihub.user.session.cookie-secure", "kasihub.user.session.cookie-same-site", "USER_SESSION_COOKIE", errors);
        validateCookieSecurity("kasihub.admin.session.cookie-secure", "kasihub.admin.session.cookie-same-site", "ADMIN_SESSION_COOKIE", errors);
        validateCookieSecurity("kasihub.csrf.cookie-secure", "kasihub.csrf.cookie-same-site", "CSRF_COOKIE", errors);

        validateEmailConfig(errors);

        if (!errors.isEmpty()) {
            throw new IllegalStateException(
                    "Invalid Render pilot configuration (SPRING_PROFILES_ACTIVE=render):\n - "
                            + String.join("\n - ", errors)
            );
        }
    }

    private void validateDatabaseUrl(String rawUrl, String envVarName, boolean allowPooler, List<String> errors) {
        String lower = rawUrl.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("jdbc:postgresql:")) {
            errors.add(envVarName + " must be a PostgreSQL JDBC URL (jdbc:postgresql:...).");
            return;
        }
        if (containsLocalHost(lower)) {
            errors.add(envVarName + " must not point to localhost or 127.0.0.1 in render profile.");
        }
        boolean hasTls = lower.contains("sslmode=require")
                || lower.contains("sslmode=verify-ca")
                || lower.contains("sslmode=verify-full");
        if (!hasTls) {
            errors.add(envVarName + " must enforce TLS (sslmode=require, verify-ca, or verify-full) for Neon connectivity.");
        }
        if (allowPooler && lower.contains("-pooler.") && !lower.contains("preparethreshold=0")) {
            errors.add(envVarName + " uses a PgBouncer pooled (-pooler) endpoint without prepareThreshold=0, which breaks JDBC prepared statements in transaction pooling mode.");
        }
    }

    private void validateEmailConfig(List<String> errors) {
        String provider = environment.getProperty("kasihub.mail.provider", "disabled").trim().toLowerCase(Locale.ROOT);
        if ("disabled".equals(provider)) {
            log.info("kasihub.mail.provider=disabled under render profile (portfolio demo mode: outbound email disabled).");
            return;
        }

        String mailFrom = requireNonBlank("kasihub.mail.from", "MAIL_FROM", errors);
        if (mailFrom != null && mailFrom.toLowerCase(Locale.ROOT).endsWith(".local")) {
            errors.add("MAIL_FROM must not use a .local development address in render profile.");
        }

        if ("brevo".equals(provider) || "resend".equals(provider)) {
            requireNonBlank("kasihub.mail.api.key", "EMAIL_API_KEY", errors);
            String apiUrl = getPropertySafely("kasihub.mail.api.url");
            if (StringUtils.hasText(apiUrl) && !apiUrl.trim().toLowerCase(Locale.ROOT).startsWith("https://")) {
                errors.add("EMAIL_API_URL must use https:// when overridden in render profile.");
            }
        } else if ("smtp".equals(provider)) {
            log.warn("kasihub.mail.provider=smtp is configured under the render profile; note that Render Free blocks outbound SMTP ports 25, 465, and 587.");
            String mailHost = requireNonBlank("spring.mail.host", "MAIL_HOST", errors);
            if (mailHost != null && containsLocalHost(mailHost.toLowerCase(Locale.ROOT))) {
                errors.add("MAIL_HOST must not point to localhost or 127.0.0.1 in render profile.");
            }
            boolean smtpAuth = Boolean.parseBoolean(
                    environment.getProperty("spring.mail.properties.mail.smtp.auth", "true")
            );
            if (smtpAuth) {
                requireNonBlank("spring.mail.username", "MAIL_USERNAME", errors);
                requireNonBlank("spring.mail.password", "MAIL_PASSWORD", errors);
            }
        } else {
            errors.add("EMAIL_PROVIDER value '" + provider + "' is unsupported; use 'disabled', 'brevo', 'resend', or 'smtp'.");
        }
    }

    private String getPropertySafely(String propertyName) {
        try {
            return environment.getProperty(propertyName);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private String requireNonBlank(String propertyName, String envVarName, List<String> errors) {
        String value;
        try {
            value = environment.getProperty(propertyName);
        } catch (IllegalArgumentException ex) {
            errors.add("Missing required render environment variable: " + envVarName);
            return null;
        }
        if (!StringUtils.hasText(value)) {
            errors.add("Required render environment variable " + envVarName + " must not be blank.");
            return null;
        }
        return value.trim();
    }

    private void validateCookieSecurity(String secureProp, String sameSiteProp, String label, List<String> errors) {
        String secureRaw = environment.getProperty(secureProp);
        if (secureRaw != null && !"true".equalsIgnoreCase(secureRaw.trim())) {
            errors.add(label + "_SECURE must be true in render profile.");
        }
        String sameSite = environment.getProperty(sameSiteProp);
        if (StringUtils.hasText(sameSite)) {
            String normalized = sameSite.trim();
            if (!"Strict".equalsIgnoreCase(normalized)
                    && !"Lax".equalsIgnoreCase(normalized)
                    && !"None".equalsIgnoreCase(normalized)) {
                errors.add(label + "_SAME_SITE value '" + sameSite + "' must be Strict, Lax, or None.");
            }
        }
    }

    private static boolean containsLocalHost(String lowerValue) {
        return lowerValue.contains("localhost")
                || lowerValue.contains("127.0.0.1")
                || lowerValue.contains("[::1]");
    }
}
