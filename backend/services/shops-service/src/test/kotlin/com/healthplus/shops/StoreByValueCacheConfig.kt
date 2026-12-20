package com.healthplus.shops

import org.springframework.boot.autoconfigure.cache.CacheManagerCustomizer
import org.springframework.cache.concurrent.ConcurrentMapCacheManager
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Tests use the in-memory cache; storing by value makes it Java-serialize every cached result, like the Redis
 * cache in production does, so a cached view that is not Serializable fails here instead of on a server.
 */
@Configuration
class StoreByValueCacheConfig {
    @Bean
    fun storeByValue() = CacheManagerCustomizer<ConcurrentMapCacheManager> { it.isStoreByValue = true }
}
