package co.za.kasihub.admin;

import co.za.kasihub.Config.ApiRateLimiter;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.admin.dto.CreateAdminAccountRequestDto;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AdminPortalSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AdminAuthService adminAuthService;

    @Autowired
    private AdminAccountRepository adminAccountRepository;

    @Autowired
    private AdminSessionRepository adminSessionRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ApiRateLimiter apiRateLimiter;

    @BeforeEach
    void cleanAdminTables() {
        adminSessionRepository.deleteAll();
        adminAccountRepository.deleteAll();
        apiRateLimiter.clearAll();
    }

    @Test
    void regularUserRegistration_blocksAdminRoleAndAllowsNormalUserFlow() throws Exception {
        // CSRF enforcement: mutating request without CSRF token is rejected
        mockMvc.perform(post("/api/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"test@kasihub.co.za\",\"password\":\"Pass123!\"}"))
                .andExpect(status().isForbidden());

        // Attempt to register with ADMIN role via public endpoint -> rejected
        mockMvc.perform(post("/api/users/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Fake Admin",
                                  "phoneNumber": "0729998888",
                                  "email": "fakeadmin@kasihub.co.za",
                                  "password": "Password123!",
                                  "userRole": "ADMIN"
                                }
                                """))
                .andExpect(status().isBadRequest());

        // Normal user registration and login remain fully functional
        MvcResult regResult = mockMvc.perform(post("/api/users/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Lerato Resident",
                                  "phoneNumber": "0721112222",
                                  "email": "lerato.resident@kasihub.co.za",
                                  "password": "UserPass123!",
                                  "userRole": "USER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().exists("Content-Security-Policy"))
                .andExpect(jsonPath("$.email").value("lerato.resident@kasihub.co.za"))
                .andReturn();

        Cookie userSessionCookie = regResult.getResponse().getCookie("JSESSIONID");
        assertThat(userSessionCookie).isNotNull();

        // Authenticated regular user MUST be denied access to admin APIs
        mockMvc.perform(get("/api/admin/dashboard/overview").cookie(userSessionCookie))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/auth/me").cookie(userSessionCookie))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/accounts").cookie(userSessionCookie))
                .andExpect(status().isUnauthorized());

        // Authenticated regular user MUST be denied PII lookup / user enumeration endpoints
        mockMvc.perform(get("/api/users/email").param("email", "lerato.resident@kasihub.co.za").cookie(userSessionCookie))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/users/full-name").param("fullName", "Lerato Resident").cookie(userSessionCookie))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/users/exists").param("email", "lerato.resident@kasihub.co.za").cookie(userSessionCookie))
                .andExpect(status().isForbidden());

        // Regular user cannot sign in through admin login endpoint
        mockMvc.perform(post("/api/admin/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "lerato.resident@kasihub.co.za",
                                  "password": "UserPass123!"
                                }
                                """))
                .andExpect(status().isUnauthorized());

        // Regular user cannot escalate privileges via direct /api/users/{id} PUT
        User savedUser = userRepository.findByEmailIgnoreCase("lerato.resident@kasihub.co.za").orElseThrow();
        mockMvc.perform(put("/api/users/" + savedUser.getUserId()).with(csrf())
                        .cookie(userSessionCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Lerato\",\"userRole\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());

        // Critical regression: unauthenticated PATCH /api/users/password must be blocked and leave password unchanged
        mockMvc.perform(patch("/api/users/password").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"lerato.resident@kasihub.co.za\",\"newPassword\":\"HijackedPass999!\"}"))
                .andExpect(status().isForbidden());

        User afterAttempt = userRepository.findByEmailIgnoreCase("lerato.resident@kasihub.co.za").orElseThrow();
        assertThat(passwordEncoder.matches("UserPass123!", afterAttempt.getHashedPassword())).isTrue();
        assertThat(passwordEncoder.matches("HijackedPass999!", afterAttempt.getHashedPassword())).isFalse();
    }

    @Test
    void adminAuthentication_enforcesStrictSeparationRbacExpiryAndLogout() throws Exception {
        // Provision SUPER_ADMIN via controlled backend service (no public endpoint)
        adminAuthService.provisionAdmin(new CreateAdminAccountRequestDto(
                "Thandi SuperAdmin",
                "thandi.admin@kasihub.co.za",
                "SuperSecureAdminPass#2026",
                AdminLevel.SUPER_ADMIN
        ));

        // Admin CSRF enforcement: missing CSRF token is rejected
        mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "thandi.admin@kasihub.co.za",
                                  "password": "SuperSecureAdminPass#2026"
                                }
                                """))
                .andExpect(status().isForbidden());

        // Administrator CANNOT accidentally authenticate through regular user login flow
        mockMvc.perform(post("/api/users/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "thandi.admin@kasihub.co.za",
                                  "password": "SuperSecureAdminPass#2026"
                                }
                                """))
                .andExpect(status().isUnauthorized());

        // Defense-in-depth: even if a legacy users row had Role.ADMIN, regular /api/users/login rejects it
        User legacyAdminUser = new User();
        legacyAdminUser.setFullName("Legacy Admin Row");
        legacyAdminUser.setPhoneNumber("0720001111");
        legacyAdminUser.setEmail("legacy.admin.row@kasihub.co.za");
        legacyAdminUser.setHashedPassword(passwordEncoder.encode("LegacyAdminPass123!"));
        legacyAdminUser.setUserRole(Role.ADMIN);
        legacyAdminUser.setCreatedAt(Instant.now());
        userRepository.save(legacyAdminUser);

        mockMvc.perform(post("/api/users/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "legacy.admin.row@kasihub.co.za",
                                  "password": "LegacyAdminPass123!"
                                }
                                """))
                .andExpect(status().isUnauthorized());

        // Administrator logs in through dedicated /api/admin/auth/login endpoint
        MvcResult loginResult = mockMvc.perform(post("/api/admin/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "thandi.admin@kasihub.co.za",
                                  "password": "SuperSecureAdminPass#2026"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("thandi.admin@kasihub.co.za"))
                .andExpect(jsonPath("$.adminLevel").value("SUPER_ADMIN"))
                .andReturn();

        String setCookieHeader = loginResult.getResponse().getHeader("Set-Cookie");
        assertThat(setCookieHeader).contains(AdminSessionAuthenticationFilter.ADMIN_SESSION_COOKIE_NAME);
        assertThat(setCookieHeader).contains("HttpOnly");
        assertThat(setCookieHeader).contains("Path=/api/admin");

        Cookie adminCookie = loginResult.getResponse()
                .getCookie(AdminSessionAuthenticationFilter.ADMIN_SESSION_COOKIE_NAME);
        assertThat(adminCookie).isNotNull();

        // Authenticated admin accesses /api/admin/auth/me and /api/admin/dashboard/overview
        mockMvc.perform(get("/api/admin/auth/me").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("thandi.admin@kasihub.co.za"));

        mockMvc.perform(get("/api/admin/dashboard/overview").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeAdministrators").value(1))
                .andExpect(jsonPath("$.listingsByCategory").isArray());

        // SUPER_ADMIN provisions a MODERATOR via protected /api/admin/accounts
        mockMvc.perform(post("/api/admin/accounts").with(csrf())
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Sipho Moderator",
                                  "email": "sipho.mod@kasihub.co.za",
                                  "password": "ModeratorSecurePass#2026",
                                  "adminLevel": "MODERATOR"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.adminLevel").value("MODERATOR"));

        // MODERATOR logs in -> can view dashboard overview, but is FORBIDDEN on /api/admin/accounts
        MvcResult modLogin = mockMvc.perform(post("/api/admin/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "sipho.mod@kasihub.co.za",
                                  "password": "ModeratorSecurePass#2026"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();

        Cookie modCookie = modLogin.getResponse()
                .getCookie(AdminSessionAuthenticationFilter.ADMIN_SESSION_COOKIE_NAME);
        assertThat(modCookie).isNotNull();

        mockMvc.perform(get("/api/admin/dashboard/overview").cookie(modCookie))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/accounts").cookie(modCookie))
                .andExpect(status().isForbidden());

        // Invalid/tampered cookie is rejected
        Cookie invalidCookie = new Cookie(AdminSessionAuthenticationFilter.ADMIN_SESSION_COOKIE_NAME, "forged-token-123");
        mockMvc.perform(get("/api/admin/dashboard/overview").cookie(invalidCookie))
                .andExpect(status().isUnauthorized());

        // Logout invalidates the admin session in DB -> subsequent use of the same cookie is rejected
        mockMvc.perform(post("/api/admin/auth/logout").with(csrf()).cookie(adminCookie))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/admin/dashboard/overview").cookie(adminCookie))
                .andExpect(status().isUnauthorized());

        // Expired admin session is rejected
        AdminSession modSession = adminSessionRepository.findAll().stream()
                .filter(s -> s.getRevokedAt() == null)
                .findFirst()
                .orElseThrow();
        modSession.setExpiresAt(Instant.now().minus(5, ChronoUnit.MINUTES));
        adminSessionRepository.save(modSession);

        mockMvc.perform(get("/api/admin/dashboard/overview").cookie(modCookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminLogin_enforcesRateLimitingOnRepeatedFailures() throws Exception {
        for (int i = 0; i < ApiRateLimiter.MAX_ADMIN_LOGIN_PER_EMAIL; i++) {
            mockMvc.perform(post("/api/admin/auth/login").with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"bruteforce@kasihub.co.za\",\"password\":\"WrongPassword123!\"}"))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/admin/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"bruteforce@kasihub.co.za\",\"password\":\"WrongPassword123!\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    @Test
    void healthProbeCorrelationIdAndSelfServiceAccountDeletion_workEndToEnd() throws Exception {
        // Public health probe + X-Request-Id correlation header
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.status").value("UP"));

        // Register a user and verify DELETE /api/users/me requires correct password
        MvcResult reg = mockMvc.perform(post("/api/users/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Delete Me User",
                                  "phoneNumber": "0723334444",
                                  "email": "delete.me@kasihub.co.za",
                                  "password": "DeletePass123!",
                                  "userRole": "USER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        MockHttpSession userSession = (MockHttpSession) reg.getRequest().getSession(false);
        assertThat(userSession).isNotNull();

        mockMvc.perform(delete("/api/users/me").with(csrf())
                        .session(userSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"WrongPassword!\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(delete("/api/users/me").with(csrf())
                        .session(userSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"DeletePass123!\"}"))
                .andExpect(status().isNoContent());

        assertThat(userRepository.findByEmailIgnoreCase("delete.me@kasihub.co.za")).isEmpty();
    }
}
