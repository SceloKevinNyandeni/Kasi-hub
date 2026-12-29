package co.za.kasihub.Config;

import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.email.EmailService;
import co.za.kasihub.email.HttpEmailServiceImpl;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the Render Free pilot configuration (application-render.properties):
 * - Activates HTTPS Email API (HttpEmailServiceImpl) instead of SMTP.
 * - Exposes /actuator/health/readiness and /actuator/health/liveness while denying /actuator/prometheus.
 * - Enforces exact HTTPS CORS origins, SPA CSRF protection, and host-only Secure HttpOnly cookies.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(
        locations = "classpath:application-render.properties",
        properties = {
                "DB_URL=jdbc:h2:mem:render_test_db;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "DB_USERNAME=sa",
                "DB_PASSWORD=",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "spring.flyway.enabled=false",
                "CORS_ALLOWED_ORIGINS=https://kasi-hub.pages.dev",
                "DEMO_MODE_ENABLED=false",
                "EMAIL_PROVIDER=brevo",
                "EMAIL_API_KEY=xkeysib-test-key",
                "MAIL_FROM=noreply@kasihub.co.za"
        }
)
class RenderProfileSecurityAndHealthTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmailService emailService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ApiRateLimiter apiRateLimiter;

    @BeforeEach
    void setUp() {
        apiRateLimiter.clearAll();
        userRepository.deleteAll();
    }

    @AfterEach
    void tearDown() {
        apiRateLimiter.clearAll();
        userRepository.deleteAll();
    }

    @Test
    void renderProfile_activatesHttpsEmailServiceInsteadOfSmtp() {
        assertThat(emailService).isInstanceOf(HttpEmailServiceImpl.class);
    }

    @Test
    void renderProfile_exposesHealthProbesAndDeniesPrometheus() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isForbidden());
    }

    @Test
    void renderProfile_enforcesCloudflarePagesCorsCsrfAndHostOnlySecureCookies() throws Exception {
        mockMvc.perform(options("/api/v1/categories")
                        .header(HttpHeaders.ORIGIN, "https://kasi-hub.pages.dev")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://kasi-hub.pages.dev"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));

        mockMvc.perform(options("/api/v1/categories")
                        .header(HttpHeaders.ORIGIN, "https://untrusted.pages.dev")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));

        MvcResult csrfResult = mockMvc.perform(get("/api/csrf")
                        .header(HttpHeaders.ORIGIN, "https://kasi-hub.pages.dev"))
                .andExpect(status().isOk())
                .andReturn();

        Cookie xsrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrfCookie).isNotNull();
        assertThat(xsrfCookie.getSecure()).isTrue();
        assertThat(xsrfCookie.getDomain()).isNull();
        assertThat(xsrfCookie.getAttribute("SameSite")).isEqualTo("Lax");

        String registerPayload = """
                {
                  "fullName": "Lerato Pilot",
                  "phoneNumber": "0739876543",
                  "email": "lerato.render@kasihub.co.za",
                  "password": "StrongPassword123!",
                  "userRole": "USER"
                }
                """;

        mockMvc.perform(post("/api/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerPayload))
                .andExpect(status().isForbidden());

        MvcResult registerResult = mockMvc.perform(post("/api/users/register")
                        .cookie(new Cookie("XSRF-TOKEN", xsrfCookie.getValue()))
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerPayload))
                .andExpect(status().isCreated())
                .andReturn();

        String sessionCookie = registerResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(h -> h.startsWith("JSESSIONID="))
                .findFirst()
                .orElseThrow();

        assertThat(sessionCookie)
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Lax")
                .contains("Path=/")
                .doesNotContain("Domain=");
    }
}
