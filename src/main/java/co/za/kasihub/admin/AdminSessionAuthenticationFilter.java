package co.za.kasihub.admin;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * Authenticates requests on {@code /api/admin/**} strictly using the dedicated
 * {@code KASIHUB_ADMIN_SESSION} HttpOnly cookie validated against {@code admin_sessions}.
 * Never reads regular-user {@code JSESSIONID} sessions.
 */
public class AdminSessionAuthenticationFilter extends OncePerRequestFilter {

    public static final String ADMIN_SESSION_COOKIE_NAME = "KASIHUB_ADMIN_SESSION";

    private final AdminAuthService adminAuthService;

    public AdminSessionAuthenticationFilter(AdminAuthService adminAuthService) {
        this.adminAuthService = adminAuthService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            String rawToken = extractAdminSessionCookie(request);
            if (rawToken != null) {
                Optional<AdminPrincipal> principalOpt = adminAuthService.validateSessionToken(rawToken);
                if (principalOpt.isPresent()) {
                    AdminPrincipal principal = principalOpt.get();
                    UsernamePasswordAuthenticationToken auth = UsernamePasswordAuthenticationToken.authenticated(
                            principal,
                            null,
                            principal.getAuthorities()
                    );
                    SecurityContext context = SecurityContextHolder.createEmptyContext();
                    context.setAuthentication(auth);
                    SecurityContextHolder.setContext(context);
                }
            }
        }
        filterChain.doFilter(request, response);
    }

    public static String extractAdminSessionCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (ADMIN_SESSION_COOKIE_NAME.equals(cookie.getName())) {
                String value = cookie.getValue();
                return (value != null && !value.isBlank()) ? value.trim() : null;
            }
        }
        return null;
    }
}
