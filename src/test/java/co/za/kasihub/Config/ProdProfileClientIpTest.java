package co.za.kasihub.Config;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies under the active {@code prod} profile that:
 * - ClientIpResolver ignores spoofed True-Client-IP / CF-Connecting-IP / X-KasiHub-Client-IP headers
 *   and preserves existing remoteAddr-based rate limiting.
 * - Capabilities endpoint reports demoMode=false, registrationEnabled=true, and zero demo accounts.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("prod")
@TestPropertySource(properties = {
        "DB_URL=jdbc:h2:mem:prod_ip_test_db;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "DB_USERNAME=sa",
        "DB_PASSWORD=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "CORS_ALLOWED_ORIGINS=https://app.kasihub.co.za",
        "MAIL_HOST=smtp.example.com",
        "MAIL_USERNAME=mailer",
        "MAIL_PASSWORD=secret",
        "MAIL_FROM=noreply@kasihub.co.za",
        "kasihub.proxy.shared-secret=prod-secret-should-still-be-ignored"
})
class ProdProfileClientIpTest {

    // Bypass PostgreSQL URL check in ProductionConfigValidator so we can boot real prod beans against H2
    @MockitoBean
    private ProductionConfigValidator productionConfigValidator;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApiRateLimiter apiRateLimiter;

    @BeforeEach
    void setUp() {
        apiRateLimiter.clearAll();
    }

    @AfterEach
    void tearDown() {
        apiRateLimiter.clearAll();
    }

    @Test
    void prodProfile_ignoresSpoofedTrueClientIpAndEnforcesPerIpRateLimitOnRemoteAddr() throws Exception {
        MvcResult csrfRes = mockMvc.perform(get("/api/csrf")).andExpect(status().isOk()).andReturn();
        Cookie xsrf = csrfRes.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();

        // Rotate spoofed True-Client-IP and CF-Connecting-IP on every request from the same remoteAddr (127.0.0.1).
        // Under prod, ClientIpResolver MUST ignore True-Client-IP, so all attempts share 127.0.0.1 and hit 429.
        for (int i = 0; i < ApiRateLimiter.MAX_USER_LOGIN_PER_IP; i++) {
            mockMvc.perform(post("/api/users/login")
                            .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                            .header("X-XSRF-TOKEN", xsrf.getValue())
                            .header(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "198.51.100." + (i + 1))
                            .header(ClientIpResolver.HEADER_CF_CONNECTING_IP, "203.0.113." + (i + 1))
                            .header(ClientIpResolver.HEADER_PROXY_SECRET, "prod-secret-should-still-be-ignored")
                            .header(ClientIpResolver.HEADER_PROXY_CLIENT_IP, "41.13.10." + (i + 1))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"u" + i + "@example.com\",\"password\":\"WrongPass123!\",\"rememberMe\":false}"))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/users/login")
                        .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .header(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "198.51.100.250")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"final@example.com\",\"password\":\"WrongPass123!\",\"rememberMe\":false}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void prodProfile_capabilitiesReportsNoDemoModeAndZeroDemoAccounts() throws Exception {
        mockMvc.perform(get("/api/public/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demoMode").value(false))
                .andExpect(jsonPath("$.emailEnabled").value(true))
                .andExpect(jsonPath("$.registrationEnabled").value(true))
                .andExpect(jsonPath("$.demoAccounts").isEmpty());
    }
}
