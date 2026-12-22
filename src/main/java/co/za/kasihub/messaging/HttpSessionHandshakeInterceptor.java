package co.za.kasihub.messaging;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;

/**
 * Authenticates WebSocket upgrade handshakes using the existing Spring Security
 * HttpOnly JSESSIONID session. Rejects unauthenticated or anonymous connections with HTTP 401.
 */
@Component
public class HttpSessionHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_AUTHENTICATED_PRINCIPAL = "KASIHUB_WS_PRINCIPAL";

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes
    ) {
        Principal principal = resolveAuthenticatedPrincipal(request);
        if (principal == null || !isValidUserUuid(principal.getName())) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put(ATTR_AUTHENTICATED_PRINCIPAL, principal);
        return true;
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Exception exception
    ) {
        // No post-handshake state mutations required
    }

    private Principal resolveAuthenticatedPrincipal(ServerHttpRequest request) {
        Principal requestPrincipal = request.getPrincipal();
        if (isAuthenticatedUser(requestPrincipal)) {
            return requestPrincipal;
        }
        if (request instanceof ServletServerHttpRequest servletRequest) {
            HttpSession session = servletRequest.getServletRequest().getSession(false);
            if (session != null) {
                Object contextObj = session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
                if (contextObj instanceof SecurityContext securityContext) {
                    Authentication auth = securityContext.getAuthentication();
                    if (isAuthenticatedUser(auth)) {
                        return auth;
                    }
                }
            }
        }
        return null;
    }

    private static boolean isAuthenticatedUser(Principal principal) {
        if (principal == null) return false;
        if (principal instanceof AnonymousAuthenticationToken) return false;
        if (principal instanceof Authentication auth) {
            return auth.isAuthenticated() && auth.getName() != null && !auth.getName().isBlank();
        }
        return principal.getName() != null && !principal.getName().isBlank();
    }

    private static boolean isValidUserUuid(String name) {
        if (name == null || name.isBlank()) return false;
        try {
            UUID.fromString(name);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
