package co.za.kasihub.Config;

import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Enables Spring caching for read-heavy public lookups (e.g. category summaries).
 * Backed by ConcurrentMapCacheManager by default; swap to Redis in multi-node deployments
 * without changing service code.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    public static final String CATEGORY_SUMMARIES_CACHE = "categorySummaries";

    @Bean
    public CacheManager cacheManager() {
        return new ConcurrentMapCacheManager(CATEGORY_SUMMARIES_CACHE);
    }
}
