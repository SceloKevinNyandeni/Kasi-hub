package co.za.kasihub.Config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Resolves the rate-limiting client IP address.
 *
 * <ul>
 *   <li>Under non-{@code render} profiles (local dev, test, staging, and GCP {@code prod}):
 *       ALWAYS delegates unchanged to {@link HttpServletRequest#getRemoteAddr()} and ignores
 *       {@code True-Client-IP}, {@code CF-Connecting-IP}, and {@code X-KasiHub-Client-IP}.</li>
 *   <li>Under the {@code render} profile ONLY ({@code environment.acceptsProfiles(Profiles.of("render"))}):
 *       <ol>
 *         <li>If {@code PROXY_SHARED_SECRET} is configured and incoming {@code X-KasiHub-Proxy-Secret}
 *             matches in constant time, trusts a syntactically valid {@code X-KasiHub-Client-IP}
 *             injected by the Cloudflare Pages Functions reverse proxy from Cloudflare's edge
 *             {@code CF-Connecting-IP}.</li>
 *         <li>Otherwise (direct Render requests), trusts Render's edge-overwritten
 *             {@code True-Client-IP} (or {@code CF-Connecting-IP}) when syntactically valid.</li>
 *         <li>Otherwise, falls back to {@link HttpServletRequest#getRemoteAddr()}.</li>
 *       </ol>
 *       Never reads or falls back to {@code X-Forwarded-For} or {@code Forwarded}
 *       (neither leftmost nor rightmost), preventing client-header IP spoofing.</li>
 * </ul>
 */
@Component
public class ClientIpResolver {

    public static final String HEADER_PROXY_SECRET = "X-KasiHub-Proxy-Secret";
    public static final String HEADER_PROXY_CLIENT_IP = "X-KasiHub-Client-IP";
    public static final String HEADER_TRUE_CLIENT_IP = "True-Client-IP";
    public static final String HEADER_CF_CONNECTING_IP = "CF-Connecting-IP";

    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$"
    );
    // Strict syntactic check for IPv6 literals (hex digits, colons, optional embedded IPv4 tail; no whitespace/newlines)
    private static final Pattern IPV6_PATTERN = Pattern.compile(
            "^[0-9a-fA-F:]{2,45}(?:\\.(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){0,3}$"
    );

    private final boolean renderHeaderTrustActive;
    private final byte[] proxySharedSecretBytes;

    @Autowired
    public ClientIpResolver(
            Environment environment,
            @Value("${kasihub.proxy.shared-secret:}") String proxySharedSecret
    ) {
        this.renderHeaderTrustActive = environment != null
                && environment.acceptsProfiles(Profiles.of("render"));
        String trimmedSecret = proxySharedSecret == null ? "" : proxySharedSecret.trim();
        this.proxySharedSecretBytes = trimmedSecret.isEmpty()
                ? null
                : trimmedSecret.getBytes(StandardCharsets.UTF_8);
    }

    public String resolve(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        if (!renderHeaderTrustActive) {
            return normalizeFallback(request.getRemoteAddr());
        }

        // 1. Authenticated Cloudflare Pages Functions reverse proxy
        if (hasValidProxySecret(request)) {
            String proxiedIp = sanitizeIpLiteral(request.getHeader(HEADER_PROXY_CLIENT_IP));
            if (proxiedIp != null) {
                return proxiedIp;
            }
        }

        // 2. Direct Render requests: edge-overwritten single-IP headers set by Render's Cloudflare edge
        String trueClientIp = sanitizeIpLiteral(request.getHeader(HEADER_TRUE_CLIENT_IP));
        if (trueClientIp != null) {
            return trueClientIp;
        }

        String cfConnectingIp = sanitizeIpLiteral(request.getHeader(HEADER_CF_CONNECTING_IP));
        if (cfConnectingIp != null) {
            return cfConnectingIp;
        }

        // 3. Fallback to raw servlet peer address (never X-Forwarded-For)
        return normalizeFallback(request.getRemoteAddr());
    }

    private boolean hasValidProxySecret(HttpServletRequest request) {
        if (proxySharedSecretBytes == null) {
            return false;
        }
        String supplied = request.getHeader(HEADER_PROXY_SECRET);
        if (!StringUtils.hasText(supplied)) {
            return false;
        }
        byte[] suppliedBytes = supplied.trim().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(proxySharedSecretBytes, suppliedBytes);
    }

    static String sanitizeIpLiteral(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 45 || trimmed.contains(",") || trimmed.contains(" ")) {
            return null;
        }
        if (IPV4_PATTERN.matcher(trimmed).matches()) {
            return trimmed;
        }
        if (trimmed.contains(":") && IPV6_PATTERN.matcher(trimmed).matches()) {
            return trimmed.toLowerCase(Locale.ROOT);
        }
        return null;
    }

    private static String normalizeFallback(String remoteAddr) {
        return StringUtils.hasText(remoteAddr) ? remoteAddr.trim() : "unknown";
    }
}
