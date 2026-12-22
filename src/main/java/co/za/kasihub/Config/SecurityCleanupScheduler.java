package co.za.kasihub.Config;

import co.za.kasihub.admin.AdminSessionRepository;
import co.za.kasihub.passwordreset.PasswordResetService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * Periodically purges expired admin sessions and password reset records from PostgreSQL.
 */
@Configuration
@EnableScheduling
public class SecurityCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(SecurityCleanupScheduler.class);
    private static final Duration RETENTION = Duration.ofHours(24);

    private final AdminSessionRepository adminSessionRepository;
    private final PasswordResetService passwordResetService;

    public SecurityCleanupScheduler(
            AdminSessionRepository adminSessionRepository,
            PasswordResetService passwordResetService
    ) {
        this.adminSessionRepository = adminSessionRepository;
        this.passwordResetService = passwordResetService;
    }

    @Scheduled(fixedDelayString = "${kasihub.security.cleanup-interval-ms:3600000}")
    @Transactional
    public void purgeExpiredSecurityRecords() {
        Instant cutoff = Instant.now().minus(RETENTION);
        int deletedSessions = adminSessionRepository.deleteExpiredBefore(cutoff);
        int deletedResets = passwordResetService.purgeExpiredRequests(RETENTION);
        if (deletedSessions > 0 || deletedResets > 0) {
            log.info("Security cleanup removed {} expired admin sessions and {} expired reset requests",
                    deletedSessions, deletedResets);
        }
    }
}
