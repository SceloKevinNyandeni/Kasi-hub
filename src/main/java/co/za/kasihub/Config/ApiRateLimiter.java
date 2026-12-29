package co.za.kasihub.Config;

import co.za.kasihub.Exception.RateLimitExceededException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Memory-bounded sliding-window rate limiter protecting authentication and public geocoding
 * endpoints against brute-force, credential stuffing, and outbound proxy abuse.
 */
@Component
public class ApiRateLimiter {

    public static final Duration AUTH_WINDOW = Duration.ofMinutes(15);
    public static final Duration GEO_WINDOW = Duration.ofMinutes(1);

    public static final int MAX_USER_LOGIN_PER_IP = 15;
    public static final int MAX_USER_LOGIN_PER_EMAIL = 10;
    public static final int MAX_USER_REGISTER_PER_IP = 10;
    public static final int MAX_ADMIN_LOGIN_PER_IP = 10;
    public static final int MAX_ADMIN_LOGIN_PER_EMAIL = 6;
    public static final int MAX_GEO_PER_IP = 40;
    public static final int MAX_ROUTE_PER_IP = 30;
    public static final int MAX_MESSAGE_SEND_PER_USER = 40;

    private static final int MAX_BUCKET_KEYS = 5_000;

    private final Clock clock;
    private final boolean demoMode;
    private final Map<String, Deque<Instant>> userLoginIpBuckets = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> userLoginEmailBuckets = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> userRegisterIpBuckets = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> adminLoginIpBuckets = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> adminLoginEmailBuckets = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> geoIpBuckets = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> routeIpBuckets = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> messageUserBuckets = new ConcurrentHashMap<>();

    public ApiRateLimiter() {
        this(Clock.systemUTC(), false);
    }

    public ApiRateLimiter(Clock clock) {
        this(clock, false);
    }

    @Autowired
    public ApiRateLimiter(@Value("${kasihub.demo.enabled:false}") boolean demoMode) {
        this(Clock.systemUTC(), demoMode);
    }

    public ApiRateLimiter(Clock clock, boolean demoMode) {
        this.clock = clock;
        this.demoMode = demoMode;
    }

    public void checkUserLogin(String email, String clientIp) {
        Instant now = clock.instant();
        String safeIp = normalizeKey(clientIp, "unknown");
        checkAndRecord(
                userLoginIpBuckets, safeIp, MAX_USER_LOGIN_PER_IP, AUTH_WINDOW, now,
                "Too many sign-in attempts from this network. Please try again later."
        );
        // In demo mode, skip global per-email lockout for the two shared public demo accounts
        // so failed (or frequent) logins from one visitor cannot lock other visitors out.
        // Per-IP rate limiting above still protects each source IP against spam/BCrypt DoS.
        if (email != null && !email.isBlank() && !(demoMode && DemoDataSeeder.isDemoEmail(email))) {
            String safeEmail = normalizeKey(email, "");
            checkAndRecord(
                    userLoginEmailBuckets, safeEmail, MAX_USER_LOGIN_PER_EMAIL, AUTH_WINDOW, now,
                    "Too many sign-in attempts for this account. Please wait before trying again."
            );
        }
    }

    public void checkUserRegister(String clientIp) {
        Instant now = clock.instant();
        String safeIp = normalizeKey(clientIp, "unknown");
        checkAndRecord(
                userRegisterIpBuckets, safeIp, MAX_USER_REGISTER_PER_IP, AUTH_WINDOW, now,
                "Too many registration attempts from this network. Please try again later."
        );
    }

    public void checkAdminLogin(String email, String clientIp) {
        Instant now = clock.instant();
        String safeIp = normalizeKey(clientIp, "unknown");
        checkAndRecord(
                adminLoginIpBuckets, safeIp, MAX_ADMIN_LOGIN_PER_IP, AUTH_WINDOW, now,
                "Too many administrator sign-in attempts from this network. Please wait before trying again."
        );
        if (email != null && !email.isBlank()) {
            String safeEmail = normalizeKey(email, "");
            checkAndRecord(
                    adminLoginEmailBuckets, safeEmail, MAX_ADMIN_LOGIN_PER_EMAIL, AUTH_WINDOW, now,
                    "Too many administrator sign-in attempts for this account. Please try again later."
            );
        }
    }

    public void checkLocationLookup(String clientIp) {
        Instant now = clock.instant();
        String safeIp = normalizeKey(clientIp, "unknown");
        checkAndRecord(
                geoIpBuckets, safeIp, MAX_GEO_PER_IP, GEO_WINDOW, now,
                "Too many location search requests. Please wait a moment and try again."
        );
    }

    public void checkRouteLookup(String clientIp) {
        Instant now = clock.instant();
        String safeIp = normalizeKey(clientIp, "unknown");
        checkAndRecord(
                routeIpBuckets, safeIp, MAX_ROUTE_PER_IP, GEO_WINDOW, now,
                "Too many route requests. Please wait a moment and try again."
        );
    }

    public void checkMessageSend(String userKey) {
        Instant now = clock.instant();
        String safeKey = normalizeKey(userKey, "unknown");
        checkAndRecord(
                messageUserBuckets, safeKey, MAX_MESSAGE_SEND_PER_USER, GEO_WINDOW, now,
                "You are sending messages too quickly. Please wait a moment before sending again."
        );
    }

    public void clearAll() {
        userLoginIpBuckets.clear();
        userLoginEmailBuckets.clear();
        userRegisterIpBuckets.clear();
        adminLoginIpBuckets.clear();
        adminLoginEmailBuckets.clear();
        geoIpBuckets.clear();
        routeIpBuckets.clear();
        messageUserBuckets.clear();
    }

    private void checkAndRecord(
            Map<String, Deque<Instant>> buckets,
            String key,
            int maxAllowed,
            Duration window,
            Instant now,
            String errorMessage
    ) {
        if (buckets.size() > MAX_BUCKET_KEYS) {
            evictExpiredBuckets(buckets, window, now);
        }
        Deque<Instant> queue = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (queue) {
            pruneOld(queue, window, now);
            if (queue.size() >= maxAllowed) {
                Instant oldest = queue.peekFirst();
                long retryAfter = oldest != null
                        ? Math.max(1, Duration.between(now, oldest.plus(window)).toSeconds())
                        : window.toSeconds();
                throw new RateLimitExceededException(errorMessage, retryAfter);
            }
            queue.addLast(now);
        }
    }

    private void evictExpiredBuckets(Map<String, Deque<Instant>> buckets, Duration window, Instant now) {
        buckets.entrySet().removeIf(entry -> {
            Deque<Instant> q = entry.getValue();
            synchronized (q) {
                pruneOld(q, window, now);
                return q.isEmpty();
            }
        });
    }

    private void pruneOld(Deque<Instant> queue, Duration window, Instant now) {
        Instant cutoff = now.minus(window);
        while (!queue.isEmpty() && queue.peekFirst().isBefore(cutoff)) {
            queue.pollFirst();
        }
    }

    private static String normalizeKey(String value, String fallback) {
        if (value == null || value.isBlank()) return fallback;
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
