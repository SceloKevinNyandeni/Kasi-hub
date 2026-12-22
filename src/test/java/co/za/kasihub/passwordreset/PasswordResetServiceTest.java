package co.za.kasihub.passwordreset;

import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Exception.EmailDeliveryException;
import co.za.kasihub.Exception.RateLimitExceededException;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.email.EmailService;
import co.za.kasihub.passwordreset.dto.MessageResponseDto;
import co.za.kasihub.passwordreset.dto.ResetPasswordRequestDto;
import co.za.kasihub.passwordreset.dto.VerifyResetCodeResponseDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordResetRepository passwordResetRepository;

    @Mock
    private EmailService emailService;

    private PasswordEncoder passwordEncoder;
    private MutableClock clock;
    private PasswordResetRateLimiter rateLimiter;
    private PasswordResetService service;
    private User user;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        clock = new MutableClock(Instant.parse("2026-12-17T10:00:00Z"));
        rateLimiter = new PasswordResetRateLimiter(clock);
        service = new PasswordResetService(
                userRepository,
                passwordResetRepository,
                passwordEncoder,
                emailService,
                rateLimiter,
                clock
        );

        user = new User();
        user.setUserId(UUID.randomUUID());
        user.setFullName("Thabo Mokoena");
        user.setEmail("thabo@kasihub.co.za");
        user.setHashedPassword(passwordEncoder.encode("InitialPass123"));
        user.setUserRole(Role.SERVICE_PROVIDER);
    }

    @Test
    void requestPasswordReset_generatesSixDigitOtpHashesWithBcryptAndEmailsUser() {
        when(userRepository.findByEmailIgnoreCase("thabo@kasihub.co.za")).thenReturn(Optional.of(user));
        when(passwordResetRepository.save(any(PasswordResetRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        MessageResponseDto res = service.requestPasswordReset("  Thabo@KasiHub.co.za ", "127.0.0.1");
        assertThat(res.getMessage()).isEqualTo(PasswordResetService.GENERIC_FORGOT_MESSAGE);

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetCode(
                eq("thabo@kasihub.co.za"),
                eq("Thabo Mokoena"),
                otpCaptor.capture(),
                eq(10L)
        );
        String sentOtp = otpCaptor.getValue();
        assertThat(sentOtp).matches("^\\d{6}$");

        ArgumentCaptor<PasswordResetRequest> entityCaptor = ArgumentCaptor.forClass(PasswordResetRequest.class);
        verify(passwordResetRepository).invalidateOutstandingForUser(eq(user.getUserId()), any());
        verify(passwordResetRepository).save(entityCaptor.capture());

        PasswordResetRequest saved = entityCaptor.getValue();
        assertThat(saved.getVerificationCodeHash()).isNotEqualTo(sentOtp);
        assertThat(saved.getVerificationCodeHash()).startsWith("$2");
        assertThat(passwordEncoder.matches(sentOtp, saved.getVerificationCodeHash())).isTrue();
        assertThat(saved.getExpiresAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(10)));
    }

    @Test
    void requestPasswordReset_returnsGenericResponseForUnknownEmailWithoutSendingEmail() {
        when(userRepository.findByEmailIgnoreCase("unknown@kasihub.co.za")).thenReturn(Optional.empty());

        MessageResponseDto res = service.requestPasswordReset("unknown@kasihub.co.za", "127.0.0.1");

        assertThat(res.getMessage()).isEqualTo(PasswordResetService.GENERIC_FORGOT_MESSAGE);
        verify(emailService, never()).sendPasswordResetCode(anyString(), any(), anyString(), anyLong());
        verify(passwordResetRepository, never()).save(any());
    }

    @Test
    void requestPasswordReset_enforcesResendCooldownAndRateLimiting() {
        when(userRepository.findByEmailIgnoreCase("thabo@kasihub.co.za")).thenReturn(Optional.of(user));
        when(passwordResetRepository.save(any(PasswordResetRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        // First request succeeds
        service.requestPasswordReset("thabo@kasihub.co.za", "10.0.0.1");

        // Second request within 60s fails with cooldown
        clock.advance(Duration.ofSeconds(20));
        assertThatThrownBy(() -> service.requestPasswordReset("thabo@kasihub.co.za", "10.0.0.1"))
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessageContaining("seconds");

        // Advance past cooldown and send 4 more (total 5 within 15-minute window)
        for (int i = 0; i < 4; i++) {
            clock.advance(Duration.ofSeconds(65));
            service.requestPasswordReset("thabo@kasihub.co.za", "10.0.0.1");
        }

        // 6th request in same 15-minute window triggers account rate limit
        clock.advance(Duration.ofSeconds(65));
        assertThatThrownBy(() -> service.requestPasswordReset("thabo@kasihub.co.za", "10.0.0.1"))
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessageContaining("Too many password reset attempts");
    }

    @Test
    void requestPasswordReset_propagatesEmailDeliveryFailure() {
        when(userRepository.findByEmailIgnoreCase("thabo@kasihub.co.za")).thenReturn(Optional.of(user));
        when(passwordResetRepository.save(any(PasswordResetRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new EmailDeliveryException("SMTP unreachable", null))
                .when(emailService)
                .sendPasswordResetCode(anyString(), any(), anyString(), anyLong());

        assertThatThrownBy(() -> service.requestPasswordReset("thabo@kasihub.co.za", "127.0.0.1"))
                .isInstanceOf(EmailDeliveryException.class);
    }

    @Test
    void verifyResetCode_rejectsExpiredOtpAndEnforcesFiveAttemptLimit() {
        PasswordResetRequest expired = buildRequest("123456", clock.instant().minusSeconds(1));
        when(userRepository.findByEmailIgnoreCase("thabo@kasihub.co.za")).thenReturn(Optional.of(user));
        when(passwordResetRepository.findActiveByUserId(user.getUserId())).thenReturn(List.of(expired));
        when(passwordResetRepository.save(any(PasswordResetRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> service.verifyResetCode("thabo@kasihub.co.za", "123456", "127.0.0.1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expired");

        // Fresh OTP for 5-attempt lockout test
        PasswordResetRequest active = buildRequest("654321", clock.instant().plus(Duration.ofMinutes(10)));
        when(passwordResetRepository.findActiveByUserId(user.getUserId())).thenReturn(List.of(active));

        for (int attempt = 1; attempt <= 4; attempt++) {
            assertThatThrownBy(() -> service.verifyResetCode("thabo@kasihub.co.za", "000000", "127.0.0.1"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Incorrect verification code");
            assertThat(active.getAttemptCount()).isEqualTo(attempt);
            assertThat(active.getUsedAt()).isNull();
        }

        // 5th failed attempt locks out the request
        assertThatThrownBy(() -> service.verifyResetCode("thabo@kasihub.co.za", "000000", "127.0.0.1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Maximum verification attempts reached");
        assertThat(active.getAttemptCount()).isEqualTo(5);
        assertThat(active.getUsedAt()).isNotNull();
    }

    @Test
    void fullVerifyAndResetPassword_issuesHashedTokenUpdatesBcryptPasswordAndEnforcesSingleUse() {
        PasswordResetRequest active = buildRequest("482193", clock.instant().plus(Duration.ofMinutes(10)));
        when(userRepository.findByEmailIgnoreCase("thabo@kasihub.co.za")).thenReturn(Optional.of(user));
        when(passwordResetRepository.findActiveByUserId(user.getUserId())).thenReturn(List.of(active));
        when(passwordResetRepository.save(any(PasswordResetRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        // Step 2: Verify OTP -> returns raw resetToken, stores only SHA-256 hash
        VerifyResetCodeResponseDto verifyRes = service.verifyResetCode("thabo@kasihub.co.za", "482193", "127.0.0.1");
        assertThat(verifyRes.getResetToken()).isNotBlank();
        assertThat(active.getVerifiedAt()).isNotNull();
        assertThat(active.getResetTokenHash()).isEqualTo(PasswordResetService.sha256Hex(verifyRes.getResetToken()));
        assertThat(active.getResetTokenHash()).isNotEqualTo(verifyRes.getResetToken());

        // Mismatched confirmPassword is rejected
        ResetPasswordRequestDto mismatch = new ResetPasswordRequestDto();
        mismatch.setResetToken(verifyRes.getResetToken());
        mismatch.setNewPassword("NewSecure123!");
        mismatch.setConfirmPassword("Different123!");
        assertThatThrownBy(() -> service.resetPassword(mismatch))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("do not match");

        // Step 3: Valid reset updates BCrypt password, marks used, sends confirmation email
        when(passwordResetRepository.findActiveByResetTokenHash(active.getResetTokenHash()))
                .thenReturn(Optional.of(active));

        ResetPasswordRequestDto validReset = new ResetPasswordRequestDto();
        validReset.setResetToken(verifyRes.getResetToken());
        validReset.setNewPassword("NewSecure123!");
        validReset.setConfirmPassword("NewSecure123!");

        MessageResponseDto resetRes = service.resetPassword(validReset);
        assertThat(resetRes.getMessage()).isEqualTo("Your password has been successfully changed.");
        assertThat(passwordEncoder.matches("NewSecure123!", user.getHashedPassword())).isTrue();
        assertThat(active.getUsedAt()).isNotNull();
        assertThat(active.getResetTokenHash()).isNull();
        verify(emailService).sendPasswordChangedConfirmation("thabo@kasihub.co.za", "Thabo Mokoena");

        // Single-use: second call with same token fails
        when(passwordResetRepository.findActiveByResetTokenHash(PasswordResetService.sha256Hex(verifyRes.getResetToken())))
                .thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.resetPassword(validReset))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid or has expired");
    }

    @Test
    void resetPassword_rejectsExpiredResetToken() {
        PasswordResetRequest verified = buildRequest("482193", clock.instant().plus(Duration.ofMinutes(10)));
        String rawToken = "sample-high-entropy-token";
        String tokenHash = PasswordResetService.sha256Hex(rawToken);
        verified.setVerifiedAt(clock.instant().minus(Duration.ofMinutes(15)));
        verified.setResetTokenHash(tokenHash);
        verified.setResetTokenExpiresAt(clock.instant().minus(Duration.ofMinutes(1)));

        when(passwordResetRepository.findActiveByResetTokenHash(tokenHash)).thenReturn(Optional.of(verified));
        when(passwordResetRepository.save(any(PasswordResetRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        ResetPasswordRequestDto req = new ResetPasswordRequestDto();
        req.setResetToken(rawToken);
        req.setNewPassword("NewSecure123!");
        req.setConfirmPassword("NewSecure123!");

        assertThatThrownBy(() -> service.resetPassword(req))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expired");
        verify(userRepository, never()).save(any());
    }

    private PasswordResetRequest buildRequest(String otp, Instant expiresAt) {
        PasswordResetRequest req = new PasswordResetRequest();
        req.setId(UUID.randomUUID());
        req.setUser(user);
        req.setVerificationCodeHash(passwordEncoder.encode(otp));
        req.setExpiresAt(expiresAt);
        req.setAttemptCount(0);
        req.setCreatedAt(clock.instant());
        return req;
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
