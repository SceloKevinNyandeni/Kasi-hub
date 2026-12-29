package co.za.kasihub.Config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    private static MockEnvironment envWithProfile(String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return env;
    }

    @Test
    void prodProfile_ignoresSpoofedTrueClientIpCfAndProxyHeadersAndReturnsRemoteAddr() {
        ClientIpResolver resolver = new ClientIpResolver(envWithProfile("prod"), "top-secret");
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.5");
        req.addHeader(ClientIpResolver.HEADER_PROXY_SECRET, "top-secret");
        req.addHeader(ClientIpResolver.HEADER_PROXY_CLIENT_IP, "41.13.10.25");
        req.addHeader(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "198.51.100.7");
        req.addHeader(ClientIpResolver.HEADER_CF_CONNECTING_IP, "198.51.100.8");
        req.addHeader("X-Forwarded-For", "203.0.113.99");

        assertThat(resolver.resolve(req)).isEqualTo("10.0.0.5");
    }

    @Test
    void defaultProfile_returnsRemoteAddrAndIgnoresProxyHeaders() {
        ClientIpResolver resolver = new ClientIpResolver(new MockEnvironment(), "top-secret");
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("127.0.0.1");
        req.addHeader(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "198.51.100.7");
        req.addHeader(ClientIpResolver.HEADER_PROXY_SECRET, "top-secret");
        req.addHeader(ClientIpResolver.HEADER_PROXY_CLIENT_IP, "41.13.10.25");

        assertThat(resolver.resolve(req)).isEqualTo("127.0.0.1");
    }

    @Test
    void renderProfile_trustsAuthenticatedCloudflarePagesProxyAndIgnoresSpoofedXff() {
        ClientIpResolver resolver = new ClientIpResolver(envWithProfile("render"), "shared-proxy-secret-123");
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.20.0.1");
        req.addHeader(ClientIpResolver.HEADER_PROXY_SECRET, "shared-proxy-secret-123");
        req.addHeader(ClientIpResolver.HEADER_PROXY_CLIENT_IP, "41.13.10.25");
        req.addHeader(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "172.68.10.4");
        req.addHeader("X-Forwarded-For", "203.0.113.99, 172.68.10.4");

        assertThat(resolver.resolve(req)).isEqualTo("41.13.10.25");
    }

    @Test
    void renderProfile_rejectsSpoofedProxyClientIpWhenSecretMissingOrWrong() {
        ClientIpResolver resolver = new ClientIpResolver(envWithProfile("render"), "shared-proxy-secret-123");

        MockHttpServletRequest wrongSecretReq = new MockHttpServletRequest();
        wrongSecretReq.setRemoteAddr("10.20.0.1");
        wrongSecretReq.addHeader(ClientIpResolver.HEADER_PROXY_SECRET, "wrong-secret");
        wrongSecretReq.addHeader(ClientIpResolver.HEADER_PROXY_CLIENT_IP, "203.0.113.88");
        wrongSecretReq.addHeader(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "198.51.100.12");
        wrongSecretReq.addHeader("X-Forwarded-For", "203.0.113.99, 198.51.100.12");

        assertThat(resolver.resolve(wrongSecretReq)).isEqualTo("198.51.100.12");

        MockHttpServletRequest missingSecretReq = new MockHttpServletRequest();
        missingSecretReq.setRemoteAddr("10.20.0.1");
        missingSecretReq.addHeader(ClientIpResolver.HEADER_PROXY_CLIENT_IP, "203.0.113.88");
        missingSecretReq.addHeader(ClientIpResolver.HEADER_CF_CONNECTING_IP, "2001:db8::1");
        missingSecretReq.addHeader("X-Forwarded-For", "203.0.113.99");

        assertThat(resolver.resolve(missingSecretReq)).isEqualTo("2001:db8::1");
    }

    @Test
    void renderProfile_neverFallsBackToLeftmostOrRightmostXForwardedFor() {
        ClientIpResolver resolver = new ClientIpResolver(envWithProfile("render"), "");
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.20.0.9");
        req.addHeader("X-Forwarded-For", "203.0.113.1, 198.51.100.2");
        req.addHeader("Forwarded", "for=203.0.113.1");

        assertThat(resolver.resolve(req)).isEqualTo("10.20.0.9");
    }

    @Test
    void renderProfile_rejectsMalformedOrCommaInjectedIpHeaders() {
        ClientIpResolver resolver = new ClientIpResolver(envWithProfile("render"), "secret");
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.20.0.9");
        req.addHeader(ClientIpResolver.HEADER_PROXY_SECRET, "secret");
        req.addHeader(ClientIpResolver.HEADER_PROXY_CLIENT_IP, "1.2.3.4, 5.6.7.8");
        req.addHeader(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "not-an-ip");
        req.addHeader(ClientIpResolver.HEADER_CF_CONNECTING_IP, "999.999.999.999");

        assertThat(resolver.resolve(req)).isEqualTo("10.20.0.9");
    }
}
