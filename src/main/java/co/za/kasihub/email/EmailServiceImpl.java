package co.za.kasihub.email;

import co.za.kasihub.Exception.EmailDeliveryException;
import co.za.kasihub.email.templates.PasswordResetEmailTemplate;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

@Service
@ConditionalOnProperty(name = "kasihub.mail.provider", havingValue = "smtp", matchIfMissing = true)
public class EmailServiceImpl implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailServiceImpl.class);

    private final JavaMailSender mailSender;
    private final PasswordResetEmailTemplate template;
    private final String fromAddress;
    private final String fromName;

    public EmailServiceImpl(
            JavaMailSender mailSender,
            PasswordResetEmailTemplate template,
            @Value("${kasihub.mail.from:noreply@kasihub.local}") String fromAddress,
            @Value("${kasihub.mail.from-name:Kasi Hub}") String fromName
    ) {
        this.mailSender = mailSender;
        this.template = template;
        this.fromAddress = fromAddress;
        this.fromName = fromName;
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
        sendHtmlEmail(recipientEmail, subject, html, "password-reset-code");
    }

    @Override
    public void sendPasswordChangedConfirmation(String recipientEmail, String recipientName) {
        String subject = template.buildPasswordChangedSubject();
        String html = template.buildPasswordChangedHtml(recipientName);
        sendHtmlEmail(recipientEmail, subject, html, "password-changed-confirmation");
    }

    private void sendHtmlEmail(String recipientEmail, String subject, String htmlBody, String emailType) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(fromAddress, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(recipientEmail);
            helper.setSubject(subject);
            helper.setText(htmlBody, true);

            mailSender.send(message);
            log.info("Dispatched {} email successfully", emailType);
        } catch (MailException | MessagingException | UnsupportedEncodingException ex) {
            log.error("Failed to dispatch {} email: {}", emailType, ex.getClass().getSimpleName());
            throw new EmailDeliveryException(
                    "Unable to deliver verification email at the moment. Please try again shortly.",
                    ex
            );
        }
    }
}
