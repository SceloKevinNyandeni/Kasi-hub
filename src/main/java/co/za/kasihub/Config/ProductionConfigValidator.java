package co.za.kasihub.Config;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Fail-fast guardrail active only under the {@code prod} Spring profile.
 * Ensures required production environment variables are explicitly populated and do not
 * silently fall back to local development hosts, Mailpit defaults, or insecure CORS origins.
 */
@Component
@Profile("prod")
public class ProductionConfigValidator {

    private final Environment environment;

    public ProductionConfigValidator(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    public void validate() {
        List<String> errors = new ArrayList<>();

        String dbUrl = requireNonBlank("spring.datasource.url", "DB_URL", errors);
        requireNonBlank("spring.datasource.username", "DB_USERNAME", errors);
        requireNonBlank("spring.datasource.password", "DB_PASSWORD", errors);

        if (dbUrl != null) {
            String lowerDbUrl = dbUrl.toLowerCase(Locale.ROOT);
            if (!lowerDbUrl.startsWith("jdbc:postgresql:")) {
                errors.add("DB_URL must be a PostgreSQL JDBC URL (jdbc:postgresql:...).");
            }
            if (containsLocalHost(lowerDbUrl)) {
                errors.add("DB_URL must not point to localhost or 127.0.0.1 in production.");
            }
        }

        String ddlAuto = environment.getProperty("spring.jpa.hibernate.ddl-auto", "");
        if ("update".equalsIgnoreCase(ddlAuto) || "create".equalsIgnoreCase(ddlAuto) || "create-drop".equalsIgnoreCase(ddlAuto)) {
            errors.add("spring.jpa.hibernate.ddl-auto must not be '" + ddlAuto + "' in production; use 'validate'.");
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
                if ("*".equals(origin)) {
                    errors.add("CORS_ALLOWED_ORIGINS must not contain wildcard '*'.");
                } else if (!lowerOrigin.startsWith("https://")) {
                    errors.add("CORS_ALLOWED_ORIGINS entry '" + origin + "' must use https:// in production.");
                } else if (containsLocalHost(lowerOrigin)) {
                    errors.add("CORS_ALLOWED_ORIGINS entry '" + origin + "' must not reference localhost in production.");
                }
            }
        }

        String mailHost = requireNonBlank("spring.mail.host", "MAIL_HOST", errors);
        if (mailHost != null && containsLocalHost(mailHost.toLowerCase(Locale.ROOT))) {
            errors.add("MAIL_HOST must not point to localhost or 127.0.0.1 in production.");
        }

        String mailFrom = requireNonBlank("kasihub.mail.from", "MAIL_FROM", errors);
        if (mailFrom != null && mailFrom.toLowerCase(Locale.ROOT).endsWith(".local")) {
            errors.add("MAIL_FROM must not use a .local development address in production.");
        }

        boolean smtpAuth = Boolean.parseBoolean(
                environment.getProperty("spring.mail.properties.mail.smtp.auth", "true")
        );
        if (smtpAuth) {
            requireNonBlank("spring.mail.username", "MAIL_USERNAME", errors);
            requireNonBlank("spring.mail.password", "MAIL_PASSWORD", errors);
        }

        if (!errors.isEmpty()) {
            throw new IllegalStateException(
                    "Invalid production configuration (SPRING_PROFILES_ACTIVE=prod):\n - "
                            + String.join("\n - ", errors)
            );
        }
    }

    private String requireNonBlank(String propertyName, String envVarName, List<String> errors) {
        String value;
        try {
            value = environment.getProperty(propertyName);
        } catch (IllegalArgumentException ex) {
            errors.add("Missing required production environment variable: " + envVarName);
            return null;
        }
        if (!StringUtils.hasText(value)) {
            errors.add("Required production environment variable " + envVarName + " must not be blank.");
            return null;
        }
        return value.trim();
    }

    private static boolean containsLocalHost(String lowerValue) {
        return lowerValue.contains("localhost")
                || lowerValue.contains("127.0.0.1")
                || lowerValue.contains("[::1]");
    }
}
