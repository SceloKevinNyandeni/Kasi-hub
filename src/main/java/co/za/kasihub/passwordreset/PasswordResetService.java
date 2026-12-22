package co.za.kasihub.passwordreset;

import co.za.kasihub.Domain.User;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.email.EmailService;
import co.za.kasihub.passwordreset.dto.MessageResponseDto;
import co.za.kasihub.passwordreset.dto.ResetPasswordRequestDto;
import co.za.kasihub.passwordreset.dto.VerifyResetCodeResponseDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    public static final Duration OTP_EXPIRY = Duration.ofMinutes(10);
    public static final Duration RESET_TOKEN_EXPIRY = Duration.ofMinutes(10);
    public static final int MAX_VERIFICATION_ATTEMPTS = 5;
    public static final String GENERIC_FORGOT_MESSAGE =
            "If an account exists for this email address, a verification code will be sent.";

    private final UserRepository userRepository;
    private final PasswordResetRepository passwordResetRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final PasswordResetRateLimiter rateLimiter;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public PasswordResetService(
            UserRepository userRepository,
            PasswordResetRepository passwordResetRepository,
            PasswordEncoder passwordEncoder,
            EmailService emailService,
            PasswordResetRateLimiter rateLimiter
    ) {
        this(userRepository, passwordResetRepository, passwordEncoder, emailService, rateLimiter, Clock.systemUTC());
    }

    public PasswordResetService(
            UserRepository userRepository,
            PasswordResetRepository passwordResetRepository,
            PasswordEncoder passwordEncoder,
            EmailService emailService,
            PasswordResetRateLimiter rateLimiter,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.passwordResetRepository = passwordResetRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
    }

    /**
     * Operation A: Generate a 6-digit OTP, persist its BCrypt hash, and email it via EmailService.
     * Always returns a generic response regardless of whether the email exists.
     */
    @Transactional
    public MessageResponseDto requestPasswordReset(String rawEmail, String clientIp) {
        String normalizedEmail = normalizeEmail(rawEmail);
        if (normalizedEmail == null || !normalizedEmail.contains("@")) {
            throw new IllegalArgumentException("Enter a valid email address.");
        }

        rateLimiter.checkAndRecordForgotRequest(normalizedEmail, clientIp);

        Optional<User> userOpt = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (userOpt.isEmpty()) {
            return new MessageResponseDto(GENERIC_FORGOT_MESSAGE);
        }

        User user = userOpt.get();
        Instant now = clock.instant();

        // Invalidate any previous outstanding reset requests for this user
        passwordResetRepository.invalidateOutstandingForUser(user.getUserId(), now);

        String otp = generateSixDigitOtp();
        PasswordResetRequest resetRequest = new PasswordResetRequest();
        resetRequest.setUser(user);
        resetRequest.setVerificationCodeHash(passwordEncoder.encode(otp));
        resetRequest.setExpiresAt(now.plus(OTP_EXPIRY));
        resetRequest.setAttemptCount(0);
        resetRequest.setCreatedAt(now);

        passwordResetRepository.save(resetRequest);

        // Send plaintext OTP via email only (never logged or returned in API response)
        emailService.sendPasswordResetCode(
                user.getEmail(),
                user.getFullName(),
                otp,
                OTP_EXPIRY.toMinutes()
        );

        return new MessageResponseDto(GENERIC_FORGOT_MESSAGE);
    }

    /**
     * Operation B: Verify the 6-digit OTP, enforce the 5-attempt limit, and issue a temporary reset token.
     */
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public VerifyResetCodeResponseDto verifyResetCode(String rawEmail, String rawCode, String clientIp) {
        String normalizedEmail = normalizeEmail(rawEmail);
        String code = rawCode == null ? "" : rawCode.trim();

        if (normalizedEmail == null || !normalizedEmail.contains("@")) {
            throw new IllegalArgumentException("Enter a valid email address.");
        }
        if (code.length() != 6 || !code.chars().allMatch(Character::isDigit)) {
            throw new IllegalArgumentException("Verification code must be a 6-digit number.");
        }

        rateLimiter.checkAndRecordVerifyRequest(clientIp);

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new IllegalArgumentException("Invalid or expired verification code."));

        List<PasswordResetRequest> activeRequests = passwordResetRepository.findActiveByUserId(user.getUserId());
        if (activeRequests.isEmpty()) {
            throw new IllegalArgumentException("No active verification code found. Please request a new code.");
        }

        PasswordResetRequest latest = activeRequests.getFirst();
        Instant now = clock.instant();

        if (latest.getUsedAt() != null) {
            throw new IllegalArgumentException("This verification code has already been used. Please request a new code.");
        }
        if (now.isAfter(latest.getExpiresAt())) {
            latest.setUsedAt(now);
            passwordResetRepository.save(latest);
            throw new IllegalArgumentException("This verification code has expired. Please request a new code.");
        }
        if (latest.getAttemptCount() >= MAX_VERIFICATION_ATTEMPTS) {
            latest.setUsedAt(now);
            passwordResetRepository.save(latest);
            throw new IllegalArgumentException("Maximum verification attempts reached. Please request a new verification code.");
        }

        if (!passwordEncoder.matches(code, latest.getVerificationCodeHash())) {
            int updatedAttempts = latest.getAttemptCount() + 1;
            latest.setAttemptCount(updatedAttempts);
            if (updatedAttempts >= MAX_VERIFICATION_ATTEMPTS) {
                latest.setUsedAt(now);
                passwordResetRepository.save(latest);
                throw new IllegalArgumentException("Maximum verification attempts reached. Please request a new verification code.");
            }
            passwordResetRepository.save(latest);
            int remaining = MAX_VERIFICATION_ATTEMPTS - updatedAttempts;
            throw new IllegalArgumentException(
                    "Incorrect verification code. " + remaining + " attempt" + (remaining == 1 ? "" : "s") + " remaining."
            );
        }

        // Valid OTP: mark verified and issue a high-entropy single-use reset authorization token
        String rawResetToken = generateResetToken();
        latest.setVerifiedAt(now);
        latest.setResetTokenHash(sha256Hex(rawResetToken));
        latest.setResetTokenExpiresAt(now.plus(RESET_TOKEN_EXPIRY));
        passwordResetRepository.save(latest);

        return new VerifyResetCodeResponseDto(
                "Verification code confirmed.",
                rawResetToken,
                RESET_TOKEN_EXPIRY.toSeconds()
        );
    }

    /**
     * Operation C: Validate the reset authorization token, update the BCrypt password,
     * invalidate all outstanding requests, and send a confirmation email.
     */
    @Transactional
    public MessageResponseDto resetPassword(ResetPasswordRequestDto req) {
        if (req == null) {
            throw new IllegalArgumentException("Reset request is required.");
        }
        String rawToken = req.getResetToken() == null ? "" : req.getResetToken().trim();
        String newPassword = req.getNewPassword();
        String confirmPassword = req.getConfirmPassword();

        if (rawToken.isEmpty()) {
            throw new IllegalArgumentException("Reset authorization token is required.");
        }
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 128) {
            throw new IllegalArgumentException("Password must be between 8 and 128 characters.");
        }
        if (!newPassword.equals(confirmPassword)) {
            throw new IllegalArgumentException("Passwords do not match.");
        }

        String tokenHash = sha256Hex(rawToken);
        PasswordResetRequest resetRequest = passwordResetRepository.findActiveByResetTokenHash(tokenHash)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Your password reset session is invalid or has expired. Please request a new verification code."
                ));

        Instant now = clock.instant();
        if (resetRequest.getVerifiedAt() == null) {
            throw new IllegalArgumentException("Verification is required before resetting your password.");
        }
        if (resetRequest.getUsedAt() != null
                || resetRequest.getResetTokenExpiresAt() == null
                || now.isAfter(resetRequest.getResetTokenExpiresAt())) {
            resetRequest.setUsedAt(now);
            resetRequest.setResetTokenHash(null);
            passwordResetRepository.save(resetRequest);
            throw new IllegalArgumentException(
                    "Your password reset authorization has expired. Please request a new verification code."
            );
        }

        User user = resetRequest.getUser();
        user.setHashedPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        // Mark used & clear token hash, plus invalidate any other open requests for the account
        resetRequest.setUsedAt(now);
        resetRequest.setResetTokenHash(null);
        passwordResetRepository.save(resetRequest);
        passwordResetRepository.invalidateOutstandingForUser(user.getUserId(), now);

        try {
            emailService.sendPasswordChangedConfirmation(user.getEmail(), user.getFullName());
        } catch (RuntimeException ex) {
            // Password was already updated safely; log without sensitive details
            log.warn("Password updated, but confirmation email could not be delivered: {}", ex.getClass().getSimpleName());
        }

        return new MessageResponseDto("Your password has been successfully changed.");
    }

    /**
     * Safe cleanup helper for expired/used password-reset requests.
     */
    @Transactional
    public int purgeExpiredRequests(Duration retention) {
        Instant cutoff = clock.instant().minus(retention);
        return passwordResetRepository.deleteExpiredBefore(cutoff);
    }

    private String generateSixDigitOtp() {
        return String.format("%06d", secureRandom.nextInt(1_000_000));
    }

    private String generateResetToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private static String normalizeEmail(String email) {
        if (email == null) return null;
        String trimmed = email.trim().toLowerCase(Locale.ROOT);
        return trimmed.isEmpty() ? null : trimmed;
    }
}
