package co.za.kasihub.email;

import co.za.kasihub.Exception.EmailDeliveryException;
import co.za.kasihub.email.templates.PasswordResetEmailTemplate;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpEmailServiceImplTest {

    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<String> capturedAuthHeader = new AtomicReference<>();
    private final AtomicReference<String> capturedApiKeyHeader = new AtomicReference<>();
    private final AtomicReference<String> capturedBody = new AtomicReference<>();
    private final AtomicInteger responseStatus = new AtomicInteger(201);

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/send", exchange -> {
            capturedAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            capturedApiKeyHeader.set(exchange.getRequestHeaders().getFirst("api-key"));
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            capturedBody.set(new String(reqBytes, StandardCharsets.UTF_8));
            byte[] respBytes = "{\"messageId\":\"msg-123\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus.get(), respBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(respBytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/send";
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void brevoProvider_dispatchesResetCodeAndConfirmationWithApiKeyHeader() {
        HttpEmailServiceImpl service = new HttpEmailServiceImpl(
                new PasswordResetEmailTemplate(),
                "brevo",
                "xkeysib-secret-123",
                baseUrl,
                "noreply@kasihub.co.za",
                "Kasi Hub",
                5000L
        );

        service.sendPasswordResetCode("sipho@example.com", "Sipho", "482910", 10L);

        assertThat(capturedApiKeyHeader.get()).isEqualTo("xkeysib-secret-123");
        assertThat(capturedAuthHeader.get()).isNull();
        assertThat(capturedBody.get())
                .contains("\"sender\":{\"email\":\"noreply@kasihub.co.za\",\"name\":\"Kasi Hub\"}")
                .contains("\"email\":\"sipho@example.com\"")
                .contains("\"htmlContent\"")
                .contains("482910");

        service.sendPasswordChangedConfirmation("sipho@example.com", "Sipho");
        assertThat(capturedBody.get())
                .contains("\"email\":\"sipho@example.com\"")
                .contains("\"htmlContent\"");
    }

    @Test
    void resendProvider_dispatchesWithBearerAuthorizationAndHtmlField() {
        responseStatus.set(200);
        HttpEmailServiceImpl service = new HttpEmailServiceImpl(
                new PasswordResetEmailTemplate(),
                "resend",
                "re_secret_456",
                baseUrl,
                "noreply@kasihub.co.za",
                "Kasi Hub",
                5000L
        );

        service.sendPasswordResetCode("naledi@example.com", "Naledi", "773311", 10L);

        assertThat(capturedAuthHeader.get()).isEqualTo("Bearer re_secret_456");
        assertThat(capturedApiKeyHeader.get()).isNull();
        assertThat(capturedBody.get())
                .contains("\"from\":\"Kasi Hub <noreply@kasihub.co.za>\"")
                .contains("\"to\":[\"naledi@example.com\"]")
                .contains("\"html\"")
                .contains("773311");
    }

    @Test
    void upstreamError_throwsEmailDeliveryExceptionWithoutLeakingOtpOrApiKey() {
        responseStatus.set(429);
        HttpEmailServiceImpl service = new HttpEmailServiceImpl(
                new PasswordResetEmailTemplate(),
                "brevo",
                "xkeysib-top-secret-key",
                baseUrl,
                "noreply@kasihub.co.za",
                "Kasi Hub",
                5000L
        );

        assertThatThrownBy(() -> service.sendPasswordResetCode("user@example.com", "User", "991122", 10L))
                .isInstanceOf(EmailDeliveryException.class)
                .hasMessageContaining("Unable to deliver verification email")
                .hasMessageNotContaining("991122")
                .hasMessageNotContaining("xkeysib-top-secret-key");
    }

    @Test
    void missingApiKey_throwsEmailDeliveryException() {
        HttpEmailServiceImpl service = new HttpEmailServiceImpl(
                new PasswordResetEmailTemplate(),
                "brevo",
                "",
                baseUrl,
                "noreply@kasihub.co.za",
                "Kasi Hub",
                5000L
        );

        assertThatThrownBy(() -> service.sendPasswordChangedConfirmation("user@example.com", "User"))
                .isInstanceOf(EmailDeliveryException.class);
    }
}
