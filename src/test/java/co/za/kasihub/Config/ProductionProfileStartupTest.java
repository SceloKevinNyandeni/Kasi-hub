package co.za.kasihub.Config;

import co.za.kasihub.KasiHubApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies production profile property resolution, Cloud Run single-port Actuator health probes,
 * and fail-fast startup when required production environment variables are missing.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ProductionProfileStartupTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void prodProfile_resolvesCloudRunAndSecurityPropertiesFromEnvironment() {
        StandardEnvironment env = new StandardEnvironment();
        env.setActiveProfiles("prod");
        env.getPropertySources().addFirst(new MapPropertySource("prod-env", Map.ofEntries(
                Map.entry("PORT", "9095"),
                Map.entry("DB_URL", "jdbc:postgresql://10.20.30.40:5432/kasi_hub?sslmode=require"),
                Map.entry("DB_USERNAME", "kasihub_app"),
                Map.entry("DB_PASSWORD", "placeholder-db-secret"),
                Map.entry("CORS_ALLOWED_ORIGINS", "https://kasi-hub.vercel.app"),
                Map.entry("USER_SESSION_COOKIE_SAME_SITE", "None"),
                Map.entry("ADMIN_SESSION_COOKIE_SAME_SITE", "None"),
                Map.entry("MAIL_HOST", "smtp.example.com"),
                Map.entry("MAIL_PORT", "587"),
                Map.entry("MAIL_USERNAME", "smtp-user"),
                Map.entry("MAIL_PASSWORD", "placeholder-smtp-secret"),
                Map.entry("MAIL_FROM", "noreply@kasihub.co.za")
        )));

        ConfigDataEnvironmentPostProcessor.applyTo(env, new DefaultResourceLoader(), null);

        assertThat(env.getProperty("server.port")).isEqualTo("9095");
        assertThat(env.getProperty("server.shutdown")).isEqualTo("graceful");
        assertThat(env.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://10.20.30.40:5432/kasi_hub?sslmode=require");
        assertThat(env.getProperty("spring.datasource.hikari.maximum-pool-size")).isEqualTo("5");
        assertThat(env.getProperty("spring.datasource.hikari.minimum-idle")).isEqualTo("1");
        assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(env.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("false");
        assertThat(env.getProperty("kasihub.cors.allowed-origins")).isEqualTo("https://kasi-hub.vercel.app");
        assertThat(env.getProperty("kasihub.user.session.cookie-secure")).isEqualTo("true");
        assertThat(env.getProperty("kasihub.admin.session.cookie-secure")).isEqualTo("true");
        assertThat(env.getProperty("kasihub.user.session.cookie-same-site")).isEqualTo("None");
        assertThat(env.getProperty("kasihub.admin.session.cookie-same-site")).isEqualTo("None");
        assertThat(env.getProperty("management.server.port")).isNull();
        assertThat(env.getProperty("management.endpoints.web.exposure.include")).isEqualTo("health");
        assertThat(env.getProperty("management.health.mail.enabled")).isEqualTo("false");
        assertThat(env.getProperty("logging.structured.format.console")).isEqualTo("logstash");

        // Confirm validator accepts the resolved production environment
        new ProductionConfigValidator(env).validate();
    }

    @Test
    void prodProfile_failsFastWhenRequiredEnvironmentVariablesAreMissing() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(KasiHubApplication.class)
                .web(WebApplicationType.NONE)
                .profiles("prod")
                .properties(
                        "spring.main.banner-mode=off",
                        "spring.main.register-shutdown-hook=false",
                        "logging.structured.format.console=",
                        "spring.config.location=classpath:/application.properties"
                )
                .run()
        ).isInstanceOf(Exception.class);
    }

    @Test
    void healthEndpoints_exposeLivenessAndReadinessOnPrimaryPortAndDenyPrometheus() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isForbidden());
    }
}
