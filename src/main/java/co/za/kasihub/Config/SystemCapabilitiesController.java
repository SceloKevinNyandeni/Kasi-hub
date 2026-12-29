package co.za.kasihub.Config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * Exposes public runtime capability flags so the SPA can adapt UX
 * (e.g., explaining disabled email/registration features and displaying the two non-admin
 * demo accounts on the login page in the Render Free portfolio demo) without hardcoding
 * deployment assumptions into React components.
 *
 * Security: Under non-demo profiles (dev, staging, prod), {@code demoAccounts} is always empty
 * and zero passwords are ever returned. Under demo mode, only the two intentionally public
 * non-admin demo accounts are returned (never admin credentials or secrets).
 */
@RestController
@RequestMapping("/api/public")
public class SystemCapabilitiesController {

    private final boolean demoMode;
    private final boolean emailEnabled;
    private final String demoCustomerPassword;
    private final String demoProviderPassword;

    public SystemCapabilitiesController(
            @Value("${kasihub.demo.enabled:false}") boolean demoMode,
            @Value("${kasihub.mail.provider:smtp}") String mailProvider,
            @Value("${kasihub.demo.customer-password:DemoCustomer#2026}") String demoCustomerPassword,
            @Value("${kasihub.demo.provider-password:DemoProvider#2026}") String demoProviderPassword
    ) {
        this.demoMode = demoMode;
        String normalizedProvider = mailProvider == null ? "smtp" : mailProvider.trim().toLowerCase(Locale.ROOT);
        this.emailEnabled = !"disabled".equals(normalizedProvider);
        this.demoCustomerPassword = demoCustomerPassword;
        this.demoProviderPassword = demoProviderPassword;
    }

    @GetMapping("/capabilities")
    public ResponseEntity<CapabilitiesResponse> getCapabilities() {
        String emailDisabledReason = emailEnabled
                ? null
                : "Outbound email is disabled in this free portfolio demo (Render Free blocks SMTP and no custom email domain is configured).";

        boolean registrationEnabled = !demoMode;

        List<DemoAccountInfo> demoAccounts = demoMode
                ? List.of(
                        new DemoAccountInfo(
                                "USER",
                                "Demo Customer",
                                DemoDataSeeder.DEMO_CUSTOMER_EMAIL,
                                demoCustomerPassword
                        ),
                        new DemoAccountInfo(
                                "SERVICE_PROVIDER",
                                "Demo Service Provider",
                                DemoDataSeeder.DEMO_PROVIDER_EMAIL,
                                demoProviderPassword
                        )
                )
                : List.of();

        CapabilitiesResponse response = new CapabilitiesResponse(
                demoMode,
                emailEnabled,
                registrationEnabled,
                emailDisabledReason,
                demoAccounts
        );

        CacheControl cacheControl = demoMode
                ? CacheControl.noStore()
                : CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic();

        return ResponseEntity.ok()
                .cacheControl(cacheControl)
                .body(response);
    }

    public record DemoAccountInfo(String role, String label, String email, String password) {}

    public record CapabilitiesResponse(
            boolean demoMode,
            boolean emailEnabled,
            boolean registrationEnabled,
            String emailDisabledReason,
            List<DemoAccountInfo> demoAccounts
    ) {}
}
