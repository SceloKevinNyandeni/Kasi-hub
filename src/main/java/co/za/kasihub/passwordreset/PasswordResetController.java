package co.za.kasihub.passwordreset;

import co.za.kasihub.passwordreset.dto.ForgotPasswordRequestDto;
import co.za.kasihub.passwordreset.dto.MessageResponseDto;
import co.za.kasihub.passwordreset.dto.ResetPasswordRequestDto;
import co.za.kasihub.passwordreset.dto.VerifyResetCodeRequestDto;
import co.za.kasihub.passwordreset.dto.VerifyResetCodeResponseDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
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
    private final boolean cookieSecure;
    private final String cookieSameSite;

    public PasswordResetController(PasswordResetService passwordResetService) {
        this(passwordResetService, false, "Lax");
    }

    @Autowired
    public PasswordResetController(
            PasswordResetService passwordResetService,
            @Value("${kasihub.user.session.cookie-secure:false}") boolean cookieSecure,
            @Value("${kasihub.user.session.cookie-same-site:Lax}") String cookieSameSite
    ) {
        this.passwordResetService = passwordResetService;
        this.cookieSecure = cookieSecure;
        this.cookieSameSite = (cookieSameSite == null || cookieSameSite.isBlank()) ? "Lax" : cookieSameSite.trim();
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<MessageResponseDto> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequestDto request,
            HttpServletRequest httpRequest
    ) {
        String clientIp = resolveClientIp(httpRequest);
        MessageResponseDto response = passwordResetService.requestPasswordReset(request.getEmail(), clientIp);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/verify-reset-code")
    public ResponseEntity<VerifyResetCodeResponseDto> verifyResetCode(
            @Valid @RequestBody VerifyResetCodeRequestDto request,
            HttpServletRequest httpRequest
    ) {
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
        MessageResponseDto response = passwordResetService.resetPassword(request);

        // Terminate any active session after a password reset so the user must sign in again
        SecurityContextHolder.clearContext();
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        ResponseCookie expired = ResponseCookie.from("JSESSIONID", "")
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/")
                .sameSite(cookieSameSite)
                .maxAge(0)
                .build();
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, expired.toString());

        return ResponseEntity.ok(response);
    }

    private String resolveClientIp(HttpServletRequest request) {
        // Rely on request.getRemoteAddr() with server.forward-headers-strategy=framework
        // so spoofable client-supplied X-Forwarded-For headers are never trusted directly.
        return request.getRemoteAddr();
    }
}
