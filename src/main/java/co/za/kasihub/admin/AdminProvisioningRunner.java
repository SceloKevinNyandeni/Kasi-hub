package co.za.kasihub.admin;

import co.za.kasihub.admin.dto.CreateAdminAccountRequestDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Controlled, opt-in administrator provisioning hook.
 * Disabled by default ({@code kasihub.admin.bootstrap.enabled=false}) and never ships
 * with hardcoded credentials. Operators invoke it once with explicit environment variables.
 */
@Component
public class AdminProvisioningRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminProvisioningRunner.class);

    private final AdminAuthService adminAuthService;
    private final boolean bootstrapEnabled;
    private final String bootstrapEmail;
    private final String bootstrapPassword;
    private final String bootstrapFullName;
    private final String bootstrapLevel;

    public AdminProvisioningRunner(
            AdminAuthService adminAuthService,
            @Value("${kasihub.admin.bootstrap.enabled:false}") boolean bootstrapEnabled,
            @Value("${kasihub.admin.bootstrap.email:}") String bootstrapEmail,
            @Value("${kasihub.admin.bootstrap.password:}") String bootstrapPassword,
            @Value("${kasihub.admin.bootstrap.full-name:}") String bootstrapFullName,
            @Value("${kasihub.admin.bootstrap.level:SUPER_ADMIN}") String bootstrapLevel
    ) {
        this.adminAuthService = adminAuthService;
        this.bootstrapEnabled = bootstrapEnabled;
        this.bootstrapEmail = bootstrapEmail;
        this.bootstrapPassword = bootstrapPassword;
        this.bootstrapFullName = bootstrapFullName;
        this.bootstrapLevel = bootstrapLevel;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!bootstrapEnabled) {
            return;
        }

        if (bootstrapEmail == null || bootstrapEmail.isBlank()
                || bootstrapPassword == null || bootstrapPassword.isBlank()
                || bootstrapFullName == null || bootstrapFullName.isBlank()) {
            throw new IllegalStateException(
                    "Admin bootstrap is enabled, but KASIHUB_ADMIN_EMAIL, KASIHUB_ADMIN_PASSWORD, "
                            + "and KASIHUB_ADMIN_FULL_NAME must all be provided via environment variables."
            );
        }

        if (adminAuthService.existsByEmail(bootstrapEmail)) {
            log.info("Admin bootstrap skipped: administrator account already provisioned.");
            return;
        }

        AdminLevel level;
        try {
            level = AdminLevel.valueOf(bootstrapLevel.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Invalid KASIHUB_ADMIN_LEVEL value: " + bootstrapLevel, ex);
        }

        adminAuthService.provisionAdmin(new CreateAdminAccountRequestDto(
                bootstrapFullName,
                bootstrapEmail,
                bootstrapPassword,
                level
        ));
        log.info("Admin bootstrap completed for configured administrator account.");
    }
}
