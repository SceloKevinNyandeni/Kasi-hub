package co.za.kasihub.passwordreset;

import co.za.kasihub.Exception.RateLimitExceededException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class PasswordResetRateLimiter {

    public static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    public static final Duration WINDOW = Duration.ofMinutes(15);
    public static final int MAX_REQUESTS_PER_ACCOUNT = 5;
    public static final int MAX_REQUESTS_PER_IP = 10;
    public static final int MAX_VERIFY_PER_IP = 20;

    private final Clock clock;
    private final Map<String, Deque<Instant>> accountRequestBuckets = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> ipRequestBuckets = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> ipVerifyBuckets = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastEmailRequestAt = new ConcurrentHashMap<>();

    public PasswordResetRateLimiter() {
        this(Clock.systemUTC());
    }

    public PasswordResetRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public void checkAndRecordForgotRequest(String normalizedEmail, String clientIp) {
        Instant now = clock.instant();
        String safeIp = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();

        // 1. Per-IP sliding window limit
        checkWindowLimit(
                ipRequestBuckets,
                safeIp,
                MAX_REQUESTS_PER_IP,
                now,
                "Too many password reset requests from this network. Please wait before trying again."
        );

        // 2. Per-account 60-second resend cooldown
        Instant lastSent = lastEmailRequestAt.get(normalizedEmail);
        if (lastSent != null) {
            Duration elapsed = Duration.between(lastSent, now);
            if (elapsed.compareTo(RESEND_COOLDOWN) < 0) {
                long remaining = Math.max(1, RESEND_COOLDOWN.minus(elapsed).toSeconds());
                throw new RateLimitExceededException(
                        "Please wait " + remaining + " seconds before requesting another verification code.",
                        remaining
                );
            }
        }

        // 3. Per-account sliding window limit
        checkWindowLimit(
                accountRequestBuckets,
                normalizedEmail,
                MAX_REQUESTS_PER_ACCOUNT,
                now,
                "Too many password reset attempts for this account. Please try again later."
        );

        recordHit(ipRequestBuckets, safeIp, now);
        recordHit(accountRequestBuckets, normalizedEmail, now);
        lastEmailRequestAt.put(normalizedEmail, now);
    }

    public void checkAndRecordVerifyRequest(String clientIp) {
        Instant now = clock.instant();
        String safeIp = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        checkWindowLimit(
                ipVerifyBuckets,
                safeIp,
                MAX_VERIFY_PER_IP,
                now,
                "Too many verification attempts from this network. Please wait before trying again."
        );
        recordHit(ipVerifyBuckets, safeIp, now);
    }

    public void clearAll() {
        accountRequestBuckets.clear();
        ipRequestBuckets.clear();
        ipVerifyBuckets.clear();
        lastEmailRequestAt.clear();
    }

    private static final int MAX_BUCKET_KEYS = 5_000;

    private void checkWindowLimit(
            Map<String, Deque<Instant>> buckets,
            String key,
            int maxAllowed,
            Instant now,
            String errorMessage
    ) {
        if (buckets.size() > MAX_BUCKET_KEYS) {
            buckets.entrySet().removeIf(entry -> {
                Deque<Instant> q = entry.getValue();
                synchronized (q) {
                    pruneOld(q, now);
                    return q.isEmpty();
                }
            });
            lastEmailRequestAt.entrySet().removeIf(e -> e.getValue().isBefore(now.minus(WINDOW)));
        }
        Deque<Instant> queue = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (queue) {
            pruneOld(queue, now);
            if (queue.size() >= maxAllowed) {
                Instant oldest = queue.peekFirst();
                long retryAfter = oldest != null
                        ? Math.max(1, Duration.between(now, oldest.plus(WINDOW)).toSeconds())
                        : WINDOW.toSeconds();
                throw new RateLimitExceededException(errorMessage, retryAfter);
            }
        }
    }

    private void recordHit(Map<String, Deque<Instant>> buckets, String key, Instant now) {
        Deque<Instant> queue = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (queue) {
            pruneOld(queue, now);
            queue.addLast(now);
        }
    }

    private void pruneOld(Deque<Instant> queue, Instant now) {
        Instant cutoff = now.minus(WINDOW);
        while (!queue.isEmpty() && queue.peekFirst().isBefore(cutoff)) {
            queue.pollFirst();
        }
    }
}
