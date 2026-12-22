package co.za.kasihub.Config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * PII-free Micrometer application counters scraped by Prometheus on the internal management port.
 */
@Component
public class ObservabilityMetrics {

    private final MeterRegistry meterRegistry;

    public ObservabilityMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void recordListingCreated(String category) {
        String safeCategory = (category == null || category.isBlank()) ? "UNKNOWN" : category;
        Counter.builder("kasihub_listings_created_total")
                .description("Total service listings created")
                .tag("category", safeCategory)
                .register(meterRegistry)
                .increment();
    }

    public void recordLoginOutcome(boolean success) {
        Counter.builder("kasihub_auth_login_total")
                .description("Total user login attempts by outcome")
                .tag("outcome", success ? "success" : "failure")
                .register(meterRegistry)
                .increment();
    }

    public void recordPasswordResetRequested() {
        Counter.builder("kasihub_password_reset_requests_total")
                .description("Total password reset requests initiated")
                .register(meterRegistry)
                .increment();
    }
}
