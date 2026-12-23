package co.za.kasihub.Config;

import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.admin.AdminAccountRepository;
import co.za.kasihub.admin.AdminAuthService;
import co.za.kasihub.admin.AdminLevel;
import co.za.kasihub.admin.AdminSessionRepository;
import co.za.kasihub.admin.dto.CreateAdminAccountRequestDto;
import co.za.kasihub.messaging.HttpSessionHandshakeInterceptor;
import co.za.kasihub.messaging.StompAuthChannelInterceptor;
import co.za.kasihub.messaging.WebSocketConfig;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.StompWebSocketEndpointRegistration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies Phase 2.2 production cookie attributes (host-only, Secure, HttpOnly, SameSite, Path),
 * SPA CSRF enforcement, credentialed CORS allow/reject rules, and WebSocket handshake authentication.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "kasihub.cors.allowed-origins=https://app.kasihub.co.za",
        "kasihub.user.session.cookie-secure=true",
        "kasihub.user.session.cookie-same-site=Lax",
        "kasihub.user.session.cookie-path=/",
        "kasihub.user.session.cookie-domain=",
        "kasihub.csrf.cookie-secure=true",
        "kasihub.csrf.cookie-same-site=Lax",
        "kasihub.csrf.cookie-path=/",
        "kasihub.csrf.cookie-domain=",
        "kasihub.admin.session.cookie-secure=true",
        "kasihub.admin.session.cookie-same-site=Strict",
        "kasihub.admin.session.cookie-path=/api/admin",
        "kasihub.admin.session.cookie-domain="
})
class CookieCorsCsrfWebSocketSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AdminSessionRepository adminSessionRepository;

    @Autowired
    private AdminAccountRepository adminAccountRepository;

    @Autowired
    private AdminAuthService adminAuthService;

    @Autowired
    private ApiRateLimiter apiRateLimiter;

    @Autowired
    private HttpSessionHandshakeInterceptor handshakeInterceptor;

    @BeforeEach
    void setUp() {
        cleanUp();
    }

    @AfterEach
    void tearDown() {
        cleanUp();
    }

    private void cleanUp() {
        apiRateLimiter.clearAll();
        adminSessionRepository.deleteAll();
        adminAccountRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void cors_allowsApprovedSharedDomainWithCredentialsAndRejectsUnapprovedOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/categories")
                        .header(HttpHeaders.ORIGIN, "https://app.kasihub.co.za")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://app.kasihub.co.za"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));

        mockMvc.perform(options("/api/v1/categories")
                        .header(HttpHeaders.ORIGIN, "https://evil.example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void csrfCookie_hasSecureHostOnlyLaxAttributesAndEnforcesHeaderOnMutations() throws Exception {
        MvcResult csrfResult = mockMvc.perform(get("/api/csrf")
                        .header(HttpHeaders.ORIGIN, "https://app.kasihub.co.za"))
                .andExpect(status().isOk())
                .andReturn();

        // In Servlet 6+ (Spring Security 7 / Tomcat 11), CookieCsrfTokenRepository maps ResponseCookie
        // to jakarta.servlet.http.Cookie with Servlet 6 attributes (SameSite stored via getAttribute).
        Cookie xsrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrfCookie).isNotNull();
        assertThat(xsrfCookie.getPath()).isEqualTo("/");
        assertThat(xsrfCookie.getSecure()).isTrue();
        assertThat(xsrfCookie.isHttpOnly()).isFalse();
        assertThat(xsrfCookie.getDomain()).isNull();
        assertThat(xsrfCookie.getAttribute("SameSite")).isEqualTo("Lax");

        String xsrfValue = xsrfCookie.getValue();

        String registerPayload = """
                {
                  "fullName": "Thabo Mokoena",
                  "phoneNumber": "0721234567",
                  "email": "thabo.cookie@kasihub.co.za",
                  "password": "StrongPassword123!",
                  "userRole": "USER"
                }
                """;

        // Missing CSRF token must be rejected with 403
        mockMvc.perform(post("/api/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerPayload))
                .andExpect(status().isForbidden());

        // Matching XSRF-TOKEN cookie + X-XSRF-TOKEN header succeeds and emits host-only Secure HttpOnly Lax JSESSIONID
        MvcResult registerResult = mockMvc.perform(post("/api/users/register")
                        .cookie(new Cookie("XSRF-TOKEN", xsrfValue))
                        .header("X-XSRF-TOKEN", xsrfValue)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerPayload))
                .andExpect(status().isCreated())
                .andReturn();

        String sessionCookieHeader = registerResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(h -> h.startsWith("JSESSIONID="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected JSESSIONID Set-Cookie header"));

        assertThat(sessionCookieHeader)
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Lax")
                .contains("Path=/")
                .doesNotContain("Domain=");
    }

    @Test
    void adminLoginCookie_hasHostOnlySecureHttpOnlyStrictScopedPathAttributes() throws Exception {
        adminAuthService.provisionAdmin(new CreateAdminAccountRequestDto(
                "Beta Admin",
                "beta.admin@kasihub.co.za",
                "SuperStrongAdmin#2026",
                AdminLevel.SUPER_ADMIN
        ));

        MvcResult csrfResult = mockMvc.perform(get("/api/admin/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        String xsrfHeader = csrfResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(h -> h.startsWith("XSRF-TOKEN="))
                .findFirst()
                .orElseThrow();
        String xsrfValue = extractCookieValue(xsrfHeader, "XSRF-TOKEN");

        MvcResult loginResult = mockMvc.perform(post("/api/admin/auth/login")
                        .cookie(new Cookie("XSRF-TOKEN", xsrfValue))
                        .header("X-XSRF-TOKEN", xsrfValue)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"beta.admin@kasihub.co.za\",\"password\":\"SuperStrongAdmin#2026\"}"))
                .andExpect(status().isOk())
                .andReturn();

        String adminCookie = loginResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(h -> h.startsWith("KASIHUB_ADMIN_SESSION="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected KASIHUB_ADMIN_SESSION Set-Cookie header"));

        assertThat(adminCookie)
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Strict")
                .contains("Path=/api/admin")
                .doesNotContain("Domain=");
    }

    @Test
    void webSocketHandshake_rejectsUnauthenticatedAndAcceptsAuthenticatedHttpSession() {
        // 1. Unauthenticated handshake must be rejected with 401
        MockHttpServletRequest anonReq = new MockHttpServletRequest("GET", "/ws");
        MockHttpServletResponse anonRes = new MockHttpServletResponse();
        Map<String, Object> anonAttrs = new HashMap<>();

        boolean anonAllowed = handshakeInterceptor.beforeHandshake(
                new ServletServerHttpRequest(anonReq),
                new ServletServerHttpResponse(anonRes),
                mock(WebSocketHandler.class),
                anonAttrs
        );
        assertThat(anonAllowed).isFalse();
        assertThat(anonRes.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());

        // 2. Authenticated HttpSession handshake succeeds and attaches user UUID principal
        UUID userId = UUID.randomUUID();
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                userId.toString(),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))
        ));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, ctx);

        MockHttpServletRequest authReq = new MockHttpServletRequest("GET", "/ws");
        authReq.setSession(session);
        MockHttpServletResponse authRes = new MockHttpServletResponse();
        Map<String, Object> authAttrs = new HashMap<>();

        boolean authAllowed = handshakeInterceptor.beforeHandshake(
                new ServletServerHttpRequest(authReq),
                new ServletServerHttpResponse(authRes),
                mock(WebSocketHandler.class),
                authAttrs
        );
        assertThat(authAllowed).isTrue();
        assertThat(authAttrs).containsKey(HttpSessionHandshakeInterceptor.ATTR_AUTHENTICATED_PRINCIPAL);
    }

    @Test
    void webSocketConfig_registersExactAllowedOriginsWithoutWildcards() {
        StompEndpointRegistry registry = mock(StompEndpointRegistry.class);
        StompWebSocketEndpointRegistration registration = mock(StompWebSocketEndpointRegistration.class);
        when(registry.addEndpoint("/ws")).thenReturn(registration);
        when(registration.setAllowedOrigins(any(String[].class))).thenReturn(registration);
        when(registration.addInterceptors(any())).thenReturn(registration);
        when(registration.setHandshakeHandler(any())).thenReturn(registration);

        WebSocketConfig config = new WebSocketConfig(
                "https://app.kasihub.co.za, https://staging.kasihub.co.za",
                handshakeInterceptor,
                mock(StompAuthChannelInterceptor.class)
        );
        config.registerStompEndpoints(registry);

        verify(registry).addEndpoint("/ws");
        verify(registration).setAllowedOrigins("https://app.kasihub.co.za", "https://staging.kasihub.co.za");
    }

    private static String extractCookieValue(String setCookieHeader, String cookieName) {
        String prefix = cookieName + "=";
        int start = setCookieHeader.indexOf(prefix);
        assertThat(start).isGreaterThanOrEqualTo(0);
        int end = setCookieHeader.indexOf(';', start);
        return end > 0
                ? setCookieHeader.substring(start + prefix.length(), end)
                : setCookieHeader.substring(start + prefix.length());
    }
}
