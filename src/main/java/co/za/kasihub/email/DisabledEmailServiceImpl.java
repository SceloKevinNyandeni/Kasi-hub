package co.za.kasihub.email;

import co.za.kasihub.Exception.EmailDeliveryException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Cleanly disabled {@link EmailService} implementation for the Render Free portfolio demo
 * ({@code kasihub.mail.provider=disabled}).
 *
 * Security guarantees:
 * <ul>
 *   <li>Never logs verification codes, reset tokens, or recipient email addresses.</li>
 *   <li>Never returns verification codes in API responses.</li>
 *   <li>Throws {@link EmailDeliveryException} (HTTP 503 via GlobalExceptionHandler), cleanly
 *       rolling back any surrounding {@code @Transactional} password-reset write.</li>
 * </ul>
 */
@Service
@ConditionalOnProperty(name = "kasihub.mail.provider", havingValue = "disabled")
public class DisabledEmailServiceImpl implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(DisabledEmailServiceImpl.class);

    public static final String DEMO_EMAIL_DISABLED_MESSAGE =
            "Outbound email is disabled in this free portfolio demo environment. Password reset via email is unavailable.";

    @Override
    public void sendPasswordResetCode(
            String recipientEmail,
            String recipientName,
            String verificationCode,
            long expiryMinutes
    ) {
        log.info("Blocked password-reset-code dispatch because email delivery is disabled (demo mode).");
        throw new EmailDeliveryException(DEMO_EMAIL_DISABLED_MESSAGE, null);
    }

    @Override
    public void sendPasswordChangedConfirmation(String recipientEmail, String recipientName) {
        log.info("Skipped password-changed-confirmation dispatch because email delivery is disabled (demo mode).");
    }
}
