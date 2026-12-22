package co.za.kasihub.passwordreset;

import co.za.kasihub.Config.SecurityConfig;
import co.za.kasihub.Exception.EmailDeliveryException;
import co.za.kasihub.Exception.GlobalExceptionHandler;
import co.za.kasihub.Exception.RateLimitExceededException;
import co.za.kasihub.passwordreset.dto.MessageResponseDto;
import co.za.kasihub.passwordreset.dto.VerifyResetCodeResponseDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = PasswordResetController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class PasswordResetControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PasswordResetService passwordResetService;

    @Test
    void forgotPassword_isPublicAndReturnsGenericMessageWithoutOtp() throws Exception {
        when(passwordResetService.requestPasswordReset(eq("user@example.com"), any()))
                .thenReturn(new MessageResponseDto(PasswordResetService.GENERIC_FORGOT_MESSAGE));

        mockMvc.perform(post("/api/auth/forgot-password").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(PasswordResetService.GENERIC_FORGOT_MESSAGE))
                .andExpect(jsonPath("$.devResetCode").doesNotExist())
                .andExpect(jsonPath("$.code").doesNotExist());
    }

    @Test
    void forgotPassword_returns429WithRetryAfterWhenRateLimited() throws Exception {
        when(passwordResetService.requestPasswordReset(eq("user@example.com"), any()))
                .thenThrow(new RateLimitExceededException("Please wait 45 seconds.", 45));

        mockMvc.perform(post("/api/auth/forgot-password").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "45"))
                .andExpect(jsonPath("$.status").value(429));
    }

    @Test
    void forgotPassword_returns503WhenEmailDeliveryFails() throws Exception {
        when(passwordResetService.requestPasswordReset(eq("user@example.com"), any()))
                .thenThrow(new EmailDeliveryException("Unable to deliver verification email.", null));

        mockMvc.perform(post("/api/auth/forgot-password").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
    }

    @Test
    void verifyResetCode_isPublicAndReturnsTemporaryResetToken() throws Exception {
        when(passwordResetService.verifyResetCode(eq("user@example.com"), eq("482193"), any()))
                .thenReturn(new VerifyResetCodeResponseDto("Verification code confirmed.", "token-abc", 600));

        mockMvc.perform(post("/api/auth/verify-reset-code").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"code\":\"482193\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resetToken").value("token-abc"))
                .andExpect(jsonPath("$.expiresInSeconds").value(600));
    }

    @Test
    void verifyResetCode_rejectsNonSixDigitOtp() throws Exception {
        mockMvc.perform(post("/api/auth/verify-reset-code").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"code\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.code").exists());
    }

    @Test
    void resetPassword_isPublicAndReturnsSuccessMessage() throws Exception {
        when(passwordResetService.resetPassword(any()))
                .thenReturn(new MessageResponseDto("Your password has been successfully changed."));

        mockMvc.perform(post("/api/auth/reset-password").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resetToken\":\"token-abc\",\"newPassword\":\"NewSecure123!\",\"confirmPassword\":\"NewSecure123!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Your password has been successfully changed."));
    }
}
