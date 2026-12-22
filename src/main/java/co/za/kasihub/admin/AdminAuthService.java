package co.za.kasihub.admin;

import co.za.kasihub.admin.dto.AdminProfileDto;
import co.za.kasihub.admin.dto.CreateAdminAccountRequestDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
import java.util.UUID;

@Service
public class AdminAuthService {

    private static final Logger log = LoggerFactory.getLogger(AdminAuthService.class);
    private static final int MIN_ADMIN_PASSWORD_LENGTH = 12;

    private final AdminAccountRepository adminAccountRepository;
    private final AdminSessionRepository adminSessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final Duration sessionTtl;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public AdminAuthService(
            AdminAccountRepository adminAccountRepository,
            AdminSessionRepository adminSessionRepository,
            PasswordEncoder passwordEncoder,
            @Value("${kasihub.admin.session.ttl-minutes:480}") long sessionTtlMinutes
    ) {
        this(
                adminAccountRepository,
                adminSessionRepository,
                passwordEncoder,
                Clock.systemUTC(),
                Duration.ofMinutes(Math.max(15, sessionTtlMinutes))
        );
    }

    AdminAuthService(
            AdminAccountRepository adminAccountRepository,
            AdminSessionRepository adminSessionRepository,
            PasswordEncoder passwordEncoder,
            Clock clock,
            Duration sessionTtl
    ) {
        this.adminAccountRepository = adminAccountRepository;
        this.adminSessionRepository = adminSessionRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.sessionTtl = sessionTtl;
    }

    public record AuthenticatedAdminSession(
            String rawSessionToken,
            AdminProfileDto profile,
            Duration maxAge
    ) {
    }

    @Transactional
    public Optional<AuthenticatedAdminSession> authenticate(
            String email,
            String rawPassword,
            String ipAddress,
            String userAgent
    ) {
        String normalizedEmail = normalizeEmail(email);
        if (normalizedEmail == null || normalizedEmail.isEmpty() || rawPassword == null || rawPassword.isEmpty()) {
            return Optional.empty();
        }

        Optional<AdminAccount> accountOpt = adminAccountRepository.findByEmailIgnoreCase(normalizedEmail);
        if (accountOpt.isEmpty()) {
            return Optional.empty();
        }

        AdminAccount account = accountOpt.get();
        if (!account.isActive()) {
            log.warn("Rejected admin login attempt for deactivated account id={}", account.getId());
            return Optional.empty();
        }

        if (account.getPasswordHash() == null || !passwordEncoder.matches(rawPassword, account.getPasswordHash())) {
            return Optional.empty();
        }

        Instant now = clock.instant();
        Instant expiresAt = now.plus(sessionTtl);
        String rawToken = generateSessionToken();
        String tokenHash = sha256Hex(rawToken);

        AdminSession session = new AdminSession();
        session.setAdmin(account);
        session.setTokenHash(tokenHash);
        session.setExpiresAt(expiresAt);
        session.setIpAddress(truncate(ipAddress, 64));
        session.setUserAgent(truncate(userAgent, 255));
        session.setCreatedAt(now);
        session.setLastAccessedAt(now);
        adminSessionRepository.save(session);

        account.setLastLoginAt(now);
        adminAccountRepository.save(account);

        AdminProfileDto profile = AdminProfileDto.fromEntity(account, expiresAt);
        return Optional.of(new AuthenticatedAdminSession(rawToken, profile, sessionTtl));
    }

    @Transactional(readOnly = true)
    public Optional<AdminPrincipal> validateSessionToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        String tokenHash = sha256Hex(rawToken.trim());
        Instant now = clock.instant();
        return adminSessionRepository.findActiveSessionWithAdmin(tokenHash, now)
                .map(session -> {
                    AdminAccount admin = session.getAdmin();
                    return new AdminPrincipal(
                            admin.getId(),
                            admin.getEmail(),
                            admin.getFullName(),
                            admin.getAdminLevel(),
                            session.getExpiresAt()
                    );
                });
    }

    @Transactional(readOnly = true)
    public Optional<AdminProfileDto> getAdminProfile(UUID adminId, Instant sessionExpiresAt) {
        if (adminId == null) {
            return Optional.empty();
        }
        return adminAccountRepository.findById(adminId)
                .filter(AdminAccount::isActive)
                .map(account -> AdminProfileDto.fromEntity(account, sessionExpiresAt));
    }

    @Transactional
    public void revokeSession(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        String tokenHash = sha256Hex(rawToken.trim());
        adminSessionRepository.revokeByTokenHash(tokenHash, clock.instant());
    }

    @Transactional
    public AdminProfileDto provisionAdmin(CreateAdminAccountRequestDto request) {
        String normalizedEmail = normalizeEmail(request.email());
        if (normalizedEmail == null || normalizedEmail.isEmpty()) {
            throw new IllegalArgumentException("Administrator email is required.");
        }
        String trimmedName = request.fullName() == null ? "" : request.fullName().trim();
        if (trimmedName.length() < 2 || trimmedName.length() > 100) {
            throw new IllegalArgumentException("Administrator full name must be between 2 and 100 characters.");
        }
        if (request.password() == null || request.password().length() < MIN_ADMIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                    "Administrator password must be at least " + MIN_ADMIN_PASSWORD_LENGTH + " characters long."
            );
        }
        if (request.adminLevel() == null) {
            throw new IllegalArgumentException("Administrator level is required.");
        }
        if (adminAccountRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new IllegalArgumentException("An administrator account with this email already exists.");
        }

        Instant now = clock.instant();
        AdminAccount account = new AdminAccount();
        account.setFullName(trimmedName);
        account.setEmail(normalizedEmail);
        account.setPasswordHash(passwordEncoder.encode(request.password()));
        account.setAdminLevel(request.adminLevel());
        account.setActive(true);
        account.setCreatedAt(now);
        account.setUpdatedAt(now);

        AdminAccount saved = adminAccountRepository.save(account);
        log.info("Provisioned administrator account id={} level={}", saved.getId(), saved.getAdminLevel());
        return AdminProfileDto.fromEntity(saved, null);
    }

    @Transactional(readOnly = true)
    public List<AdminProfileDto> listAdminAccounts() {
        return adminAccountRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(account -> AdminProfileDto.fromEntity(account, null))
                .toList();
    }

    public boolean existsByEmail(String email) {
        String normalized = normalizeEmail(email);
        return normalized != null && !normalized.isEmpty() && adminAccountRepository.existsByEmailIgnoreCase(normalized);
    }

    private String generateSessionToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }
}
