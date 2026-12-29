package co.za.kasihub.admin;

import co.za.kasihub.Config.ApiRateLimiter;
import co.za.kasihub.Config.ClientIpResolver;
import co.za.kasihub.admin.dto.AdminLoginRequestDto;
import co.za.kasihub.admin.dto.AdminProfileDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/admin/auth")
public class AdminAuthController {

    private static final String ADMIN_COOKIE_PATH = "/api/admin";

    private final AdminAuthService adminAuthService;
    private final ObjectProvider<ApiRateLimiter> apiRateLimiterProvider;
    private final ObjectProvider<ClientIpResolver> clientIpResolverProvider;
    private final boolean cookieSecure;
    private final String cookieSameSite;
    private final String cookiePath;
    private final String cookieDomain;

    public AdminAuthController(
            AdminAuthService adminAuthService,
            ObjectProvider<ApiRateLimiter> apiRateLimiterProvider,
            ObjectProvider<ClientIpResolver> clientIpResolverProvider,
            @Value("${kasihub.admin.session.cookie-secure:false}") boolean cookieSecure,
            @Value("${kasihub.admin.session.cookie-same-site:Strict}") String cookieSameSite,
            @Value("${kasihub.admin.session.cookie-path:/api/admin}") String cookiePath,
            @Value("${kasihub.admin.session.cookie-domain:}") String cookieDomain
    ) {
        this.adminAuthService = adminAuthService;
        this.apiRateLimiterProvider = apiRateLimiterProvider;
        this.clientIpResolverProvider = clientIpResolverProvider;
        this.cookieSecure = cookieSecure;
        this.cookieSameSite = (cookieSameSite == null || cookieSameSite.isBlank()) ? "Strict" : cookieSameSite.trim();
        this.cookiePath = (cookiePath == null || cookiePath.isBlank()) ? ADMIN_COOKIE_PATH : cookiePath.trim();
        this.cookieDomain = (cookieDomain == null || cookieDomain.isBlank()) ? null : cookieDomain.trim();
    }

    @GetMapping("/csrf")
    public ResponseEntity<Map<String, String>> csrf(CsrfToken csrfToken) {
        return ResponseEntity.ok(Map.of("token", csrfToken != null ? csrfToken.getToken() : ""));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(
            @Valid @RequestBody AdminLoginRequestDto request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        String ipAddress = resolveClientIp(httpRequest);
        ApiRateLimiter rateLimiter = apiRateLimiterProvider.getIfAvailable();
        if (rateLimiter != null) {
            rateLimiter.checkAdminLogin(request.email(), ipAddress);
        }
        String userAgent = httpRequest.getHeader(HttpHeaders.USER_AGENT);

        Optional<AdminAuthService.AuthenticatedAdminSession> authResult =
                adminAuthService.authenticate(request.email(), request.password(), ipAddress, userAgent);

        if (authResult.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of(
                            "status", 401,
                            "error", "Unauthorized",
                            "message", "Invalid administrator credentials."
                    ));
        }

        AdminAuthService.AuthenticatedAdminSession session = authResult.get();
        ResponseCookie cookie = buildAdminSessionCookie(session.rawSessionToken(), session.maxAge());
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return ResponseEntity.ok(session.profile());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        String rawToken = AdminSessionAuthenticationFilter.extractAdminSessionCookie(httpRequest);
        if (rawToken != null) {
            adminAuthService.revokeSession(rawToken);
        }
        SecurityContextHolder.clearContext();

        ResponseCookie expired = buildAdminSessionCookie("", Duration.ZERO);
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, expired.toString());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AdminPrincipal principal)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of(
                            "status", 401,
                            "error", "Unauthorized",
                            "message", "Administrator authentication is required."
                    ));
        }

        Optional<AdminProfileDto> profileOpt =
                adminAuthService.getAdminProfile(principal.adminId(), principal.sessionExpiresAt());
        if (profileOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of(
                            "status", 401,
                            "error", "Unauthorized",
                            "message", "Administrator session is no longer valid."
                    ));
        }
        return ResponseEntity.ok(profileOpt.get());
    }

    private ResponseCookie buildAdminSessionCookie(String value, Duration maxAge) {
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(
                        AdminSessionAuthenticationFilter.ADMIN_SESSION_COOKIE_NAME, value)
                .httpOnly(true)
                .secure(cookieSecure)
                .path(cookiePath)
                .sameSite(cookieSameSite)
                .maxAge(maxAge);
        if (cookieDomain != null) {
            builder.domain(cookieDomain);
        }
        return builder.build();
    }

    private String resolveClientIp(HttpServletRequest request) {
        ClientIpResolver resolver = clientIpResolverProvider != null ? clientIpResolverProvider.getIfAvailable() : null;
        return resolver != null ? resolver.resolve(request) : request.getRemoteAddr();
    }
}
