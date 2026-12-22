package co.za.kasihub.passwordreset;

import co.za.kasihub.Domain.User;
import co.za.kasihub.Repository.UserRepository;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * End-to-end verification of the complete password recovery workflow against a running local Mailpit
 * SMTP server (localhost:1025) and Web API (http://localhost:8025).
 * Automatically skipped when Mailpit is not running locally.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.mail.host=localhost",
        "spring.mail.port=1025",
        "spring.mail.properties.mail.smtp.auth=false",
        "spring.mail.properties.mail.smtp.starttls.enable=false",
        "kasihub.mail.from=noreply@kasihub.local",
        "kasihub.mail.from-name=Kasi Hub"
})
class MailpitEndToEndTest {

    private static final String MAILPIT_API = "http://localhost:8025/api/v1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    private boolean isMailpitReachable() {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(MAILPIT_API + "/messages"))
                    .GET()
                    .timeout(Duration.ofSeconds(2))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() == 200;
        } catch (Exception ex) {
            return false;
        }
    }

    private void clearMailpitMessages() throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(MAILPIT_API + "/messages"))
                .DELETE()
                .timeout(Duration.ofSeconds(2))
                .build();
        httpClient.send(req, HttpResponse.BodyHandlers.discarding());
    }

    private String getMailpitJson(String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(MAILPIT_API + path))
                .GET()
                .timeout(Duration.ofSeconds(3))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        return resp.body();
    }

    @Test
    void fullPasswordRecoveryWorkflow_deliversRealEmailsToMailpitAndAllowsLoginWithNewPassword() throws Exception {
        Assumptions.assumeTrue(isMailpitReachable(), "Mailpit is not running on localhost:8025");

        clearMailpitMessages();

        String email = "mailpit-e2e@kasihub.co.za";
        String oldPassword = "OldPassword123!";
        String newPassword = "NewSecurePassword456!";

        // 1. Register user via real endpoint
        mockMvc.perform(post("/api/users/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Sipho Mailpit",
                                  "phoneNumber": "0721234567",
                                  "email": "%s",
                                  "password": "%s",
                                  "userRole": "USER"
                                }
                                """.formatted(email, oldPassword)))
                .andExpect(status().isCreated());

        // 2. Operation A: POST /api/auth/forgot-password (public, no session needed)
        mockMvc.perform(post("/api/auth/forgot-password").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(PasswordResetService.GENERIC_FORGOT_MESSAGE))
                .andExpect(jsonPath("$.code").doesNotExist())
                .andExpect(jsonPath("$.devResetCode").doesNotExist());

        // 3. Retrieve captured OTP email from Mailpit API
        String listJson = getMailpitJson("/messages");
        assertThat(listJson).contains("Your Kasi Hub password reset code");
        assertThat(listJson).contains(email);

        Matcher idMatcher = Pattern.compile("\"ID\":\"([^\"]+)\"").matcher(listJson);
        assertThat(idMatcher.find()).as("Expected Mailpit message ID").isTrue();
        String otpMessageId = idMatcher.group(1);

        String messageJson = getMailpitJson("/message/" + otpMessageId);
        assertThat(messageJson).contains("Hi Sipho Mailpit,");
        assertThat(messageJson).contains("10 minutes");
        assertThat(messageJson).contains("Never share this code");

        // Extract 6-digit verification code from captured Mailpit email
        Matcher codeMatcher = Pattern.compile("continue:\\s*(\\d{6})\\s*This code expires").matcher(listJson);
        assertThat(codeMatcher.find()).as("Expected 6-digit OTP inside Mailpit email snippet").isTrue();
        String capturedOtp = codeMatcher.group(1);

        // 4. Operation B: POST /api/auth/verify-reset-code
        MvcResult verifyResult = mockMvc.perform(post("/api/auth/verify-reset-code").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"code\":\"" + capturedOtp + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resetToken").isNotEmpty())
                .andReturn();

        Matcher tokenMatcher = Pattern.compile("\"resetToken\":\"([^\"]+)\"")
                .matcher(verifyResult.getResponse().getContentAsString());
        assertThat(tokenMatcher.find()).isTrue();
        String resetToken = tokenMatcher.group(1);

        // 5. Operation C: POST /api/auth/reset-password
        MvcResult resetResult = mockMvc.perform(post("/api/auth/reset-password").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resetToken": "%s",
                                  "newPassword": "%s",
                                  "confirmPassword": "%s"
                                }
                                """.formatted(resetToken, newPassword, newPassword)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Your password has been successfully changed."))
                .andReturn();

        // Must NOT auto-authenticate the user
        assertThat(resetResult.getRequest().getSession(false)).isNull();

        // 6. Verify password-changed confirmation email also landed in Mailpit
        String afterResetListJson = getMailpitJson("/messages");
        assertThat(afterResetListJson).contains("Your Kasi Hub password was changed");

        // 7. Verify BCrypt hash persisted in DB
        User updatedUser = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertThat(updatedUser.getHashedPassword()).startsWith("$2");
        assertThat(passwordEncoder.matches(newPassword, updatedUser.getHashedPassword())).isTrue();
        assertThat(passwordEncoder.matches(oldPassword, updatedUser.getHashedPassword())).isFalse();

        // 8. Verify old password fails login and new password succeeds login
        mockMvc.perform(post("/api/users/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + oldPassword + "\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/users/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + newPassword + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }
}
