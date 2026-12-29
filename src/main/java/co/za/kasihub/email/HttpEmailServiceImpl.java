package co.za.kasihub.email;

import co.za.kasihub.Exception.EmailDeliveryException;
import co.za.kasihub.email.templates.PasswordResetEmailTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * HTTPS transactional email API implementation of {@link EmailService}.
 * Designed for environments that restrict outbound SMTP ports 25/465/587 (such as Render Free),
 * while remaining completely provider-neutral behind the existing {@link EmailService} abstraction.
 *
 * Supported providers ({@code kasihub.mail.provider}):
 * <ul>
 *   <li>{@code brevo} — Brevo Transactional Email API ({@code POST https://api.brevo.com/v3/smtp/email})</li>
 *   <li>{@code resend} — Resend Email API ({@code POST https://api.resend.com/emails})</li>
 * </ul>
 *
 * Security: Never logs API keys, verification codes, reset tokens, or raw HTML bodies.
 */
@Service
@ConditionalOnExpression("'brevo'.equalsIgnoreCase('${kasihub.mail.provider:smtp}') or 'resend'.equalsIgnoreCase('${kasihub.mail.provider:smtp}')")
public class HttpEmailServiceImpl implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(HttpEmailServiceImpl.class);

    public static final String DEFAULT_BREVO_API_URL = "https://api.brevo.com/v3/smtp/email";
    public static final String DEFAULT_RESEND_API_URL = "https://api.resend.com/emails";

    private final PasswordResetEmailTemplate template;
    private final String provider;
    private final String apiKey;
    private final URI apiUri;
    private final String fromAddress;
    private final String fromName;
    private final Duration timeout;
    private final HttpClient httpClient;

    public HttpEmailServiceImpl(
            PasswordResetEmailTemplate template,
            @Value("${kasihub.mail.provider:brevo}") String provider,
            @Value("${kasihub.mail.api.key:}") String apiKey,
            @Value("${kasihub.mail.api.url:}") String apiUrl,
            @Value("${kasihub.mail.from:noreply@kasihub.local}") String fromAddress,
            @Value("${kasihub.mail.from-name:Kasi Hub}") String fromName,
            @Value("${kasihub.mail.api.timeout-ms:10000}") long timeoutMs
    ) {
        this.template = template;
        this.provider = provider == null ? "brevo" : provider.trim().toLowerCase(Locale.ROOT);
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.fromAddress = fromAddress == null ? "" : fromAddress.trim();
        this.fromName = StringUtils.hasText(fromName) ? fromName.trim() : "Kasi Hub";
        long boundedTimeout = Math.max(1000L, Math.min(timeoutMs, 30000L));
        this.timeout = Duration.ofMillis(boundedTimeout);
        this.apiUri = resolveApiUri(this.provider, apiUrl);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(this.timeout)
                .build();
    }

    @Override
    public void sendPasswordResetCode(
            String recipientEmail,
            String recipientName,
            String verificationCode,
            long expiryMinutes
    ) {
        String subject = template.buildVerificationCodeSubject();
        String html = template.buildVerificationCodeHtml(recipientName, verificationCode, expiryMinutes);
        sendHtmlEmail(recipientEmail, recipientName, subject, html, "password-reset-code");
    }

    @Override
    public void sendPasswordChangedConfirmation(String recipientEmail, String recipientName) {
        String subject = template.buildPasswordChangedSubject();
        String html = template.buildPasswordChangedHtml(recipientName);
        sendHtmlEmail(recipientEmail, recipientName, subject, html, "password-changed-confirmation");
    }

    private void sendHtmlEmail(
            String recipientEmail,
            String recipientName,
            String subject,
            String htmlBody,
            String emailType
    ) {
        if (!StringUtils.hasText(apiKey)) {
            log.error("Cannot dispatch {} email via {}: EMAIL_API_KEY is not configured", emailType, provider);
            throw new EmailDeliveryException(
                    "Unable to deliver verification email at the moment. Please try again shortly.",
                    null
            );
        }

        String payload = "resend".equals(provider)
                ? buildResendPayload(recipientEmail, subject, htmlBody)
                : buildBrevoPayload(recipientEmail, recipientName, subject, htmlBody);

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(apiUri)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));

        if ("resend".equals(provider)) {
            reqBuilder.header("Authorization", "Bearer " + apiKey);
        } else {
            reqBuilder.header("api-key", apiKey);
        }

        try {
            HttpResponse<String> response = httpClient.send(
                    reqBuilder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                log.error("Failed to dispatch {} email via {}: upstream HTTP {}", emailType, provider, status);
                throw new EmailDeliveryException(
                        "Unable to deliver verification email at the moment. Please try again shortly.",
                        null
                );
            }
            log.info("Dispatched {} email successfully via {} HTTPS API", emailType, provider);
        } catch (EmailDeliveryException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.error("Interrupted while dispatching {} email via {}", emailType, provider);
            throw new EmailDeliveryException(
                    "Unable to deliver verification email at the moment. Please try again shortly.",
                    ex
            );
        } catch (IOException | RuntimeException ex) {
            log.error("Failed to dispatch {} email via {}: {}", emailType, provider, ex.getClass().getSimpleName());
            throw new EmailDeliveryException(
                    "Unable to deliver verification email at the moment. Please try again shortly.",
                    ex
            );
        }
    }

    private String buildBrevoPayload(String recipientEmail, String recipientName, String subject, String htmlBody) {
        String safeRecipientName = StringUtils.hasText(recipientName) ? recipientName.trim() : recipientEmail;
        return "{"
                + "\"sender\":{\"email\":" + jsonString(fromAddress) + ",\"name\":" + jsonString(fromName) + "},"
                + "\"to\":[{\"email\":" + jsonString(recipientEmail) + ",\"name\":" + jsonString(safeRecipientName) + "}],"
                + "\"subject\":" + jsonString(subject) + ","
                + "\"htmlContent\":" + jsonString(htmlBody)
                + "}";
    }

    private String buildResendPayload(String recipientEmail, String subject, String htmlBody) {
        String formattedFrom = StringUtils.hasText(fromName)
                ? fromName + " <" + fromAddress + ">"
                : fromAddress;
        return "{"
                + "\"from\":" + jsonString(formattedFrom) + ","
                + "\"to\":[" + jsonString(recipientEmail) + "],"
                + "\"subject\":" + jsonString(subject) + ","
                + "\"html\":" + jsonString(htmlBody)
                + "}";
    }

    private static URI resolveApiUri(String provider, String configuredUrl) {
        if (StringUtils.hasText(configuredUrl)) {
            return URI.create(configuredUrl.trim());
        }
        return URI.create("resend".equals(provider) ? DEFAULT_RESEND_API_URL : DEFAULT_BREVO_API_URL);
    }

    static String jsonString(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 16);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
