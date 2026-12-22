package co.za.kasihub.Config;

import co.za.kasihub.Controller.CategoryController;
import co.za.kasihub.Exception.GlobalExceptionHandler;
import co.za.kasihub.Service.IListingService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = CategoryController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class ObservabilitySecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IListingService listingService;

    @Test
    void prometheusEndpoint_isDeniedOnPublicApplicationPort() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isForbidden());
    }

    @Test
    void observabilityMetrics_recordsPiiFreeBusinessAndSecurityCounters() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ObservabilityMetrics metrics = new ObservabilityMetrics(registry);

        metrics.recordListingCreated("SCHOOL_TRANSPORT");
        metrics.recordListingCreated("SCHOOL_TRANSPORT");
        metrics.recordLoginOutcome(true);
        metrics.recordLoginOutcome(false);
        metrics.recordPasswordResetRequested();

        assertThat(registry.get("kasihub_listings_created_total")
                .tag("category", "SCHOOL_TRANSPORT").counter().count()).isEqualTo(2.0);
        assertThat(registry.get("kasihub_auth_login_total")
                .tag("outcome", "success").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("kasihub_auth_login_total")
                .tag("outcome", "failure").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("kasihub_password_reset_requests_total")
                .counter().count()).isEqualTo(1.0);
    }
}
