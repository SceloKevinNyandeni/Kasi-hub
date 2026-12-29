package co.za.kasihub.passwordreset;

import co.za.kasihub.Config.ClientIpResolver;
import co.za.kasihub.Config.DemoDataSeeder;
import co.za.kasihub.passwordreset.dto.ForgotPasswordRequestDto;
import co.za.kasihub.passwordreset.dto.MessageResponseDto;
import co.za.kasihub.passwordreset.dto.ResetPasswordRequestDto;
import co.za.kasihub.passwordreset.dto.VerifyResetCodeRequestDto;
import co.za.kasihub.passwordreset.dto.VerifyResetCodeResponseDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class PasswordResetController {

    private final PasswordResetService passwordResetService;
    private final ObjectProvider<ClientIpResolver> clientIpResolverProvider;
    private final boolean cookieSecure;
    private final String cookieSameSite;
    private final String cookiePath;
    private final String cookieDomain;
    private final boolean demoMode;

    public PasswordResetController(PasswordResetService passwordResetService) {
        this(passwordResetService, null, false, "Lax", "/", "", false);
    }

    @Autowired
    public PasswordResetController(
            PasswordResetService passwordResetService,
            ObjectProvider<ClientIpResolver> clientIpResolverProvider,
            @Value("${kasihub.user.session.cookie-secure:false}") boolean cookieSecure,
            @Value("${kasihub.user.session.cookie-same-site:Lax}") String cookieSameSite,
            @Value("${kasihub.user.session.cookie-path:/}") String cookiePath,
            @Value("${kasihub.user.session.cookie-domain:}") String cookieDomain,
            @Value("${kasihub.demo.enabled:false}") boolean demoMode
    ) {
        this.passwordResetService = passwordResetService;
        this.clientIpResolverProvider = clientIpResolverProvider;
        this.cookieSecure = cookieSecure;
        this.cookieSameSite = (cookieSameSite == null || cookieSameSite.isBlank()) ? "Lax" : cookieSameSite.trim();
        this.cookiePath = (cookiePath == null || cookiePath.isBlank()) ? "/" : cookiePath.trim();
        this.cookieDomain = (cookieDomain == null || cookieDomain.isBlank()) ? null : cookieDomain.trim();
        this.demoMode = demoMode;
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<MessageResponseDto> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequestDto request,
            HttpServletRequest httpRequest
    ) {
        if (demoMode && DemoDataSeeder.isDemoEmail(request.getEmail())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new MessageResponseDto("Password changes are disabled for demo accounts in portfolio demo mode."));
        }
        String clientIp = resolveClientIp(httpRequest);
        MessageResponseDto response = passwordResetService.requestPasswordReset(request.getEmail(), clientIp);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/verify-reset-code")
    public ResponseEntity<?> verifyResetCode(
            @Valid @RequestBody VerifyResetCodeRequestDto request,
            HttpServletRequest httpRequest
    ) {
        if (demoMode && DemoDataSeeder.isDemoEmail(request.getEmail())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new MessageResponseDto("Password changes are disabled for demo accounts in portfolio demo mode."));
        }
        String clientIp = resolveClientIp(httpRequest);
        VerifyResetCodeResponseDto response = passwordResetService.verifyResetCode(
                request.getEmail(),
                request.getCode(),
                clientIp
        );
        return ResponseEntity.ok(response);
    }

    @PostMapping("/reset-password")
    public ResponseEntity<MessageResponseDto> resetPassword(
            @Valid @RequestBody ResetPasswordRequestDto request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        if (demoMode) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new MessageResponseDto("Password changes are disabled in portfolio demo mode."));
        }
        MessageResponseDto response = passwordResetService.resetPassword(request);

        // Terminate any active session after a password reset so the user must sign in again
        SecurityContextHolder.clearContext();
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        ResponseCookie.ResponseCookieBuilder expiredBuilder = ResponseCookie.from("JSESSIONID", "")
                .httpOnly(true)
                .secure(cookieSecure)
                .path(cookiePath)
                .sameSite(cookieSameSite)
                .maxAge(0);
        if (cookieDomain != null) {
            expiredBuilder.domain(cookieDomain);
        }
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, expiredBuilder.build().toString());

        return ResponseEntity.ok(response);
    }

    private String resolveClientIp(HttpServletRequest request) {
        ClientIpResolver resolver = clientIpResolverProvider != null ? clientIpResolverProvider.getIfAvailable() : null;
        return resolver != null ? resolver.resolve(request) : request.getRemoteAddr();
    }
}
