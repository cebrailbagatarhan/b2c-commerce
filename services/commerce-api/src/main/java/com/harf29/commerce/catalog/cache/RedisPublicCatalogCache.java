package com.harf29.commerce.catalog.cache;

import java.io.Serializable;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "catalog.cache", name = "enabled", havingValue = "true")
public class RedisPublicCatalogCache implements PublicCatalogCache {
    private static final String GENERATION_KEY = "catalog:public:generation";

    private final RedisTemplate<String, Object> values;
    private final StringRedisTemplate strings;
    private final Duration ttl;

    public RedisPublicCatalogCache(
        @Qualifier("catalogRedisTemplate") RedisTemplate<String, Object> values,
        StringRedisTemplate strings,
        @Value("${catalog.cache.ttl-seconds:300}") long ttlSeconds
    ) {
        this.values = values;
        this.strings = strings;
        this.ttl = Duration.ofSeconds(Math.max(1, ttlSeconds));
    }

    @Override
    public <T extends Serializable> Optional<T> get(String key, Class<T> type) {
        Object value = values.opsForValue().get(versioned(key));
        return type.isInstance(value) ? Optional.of(type.cast(value)) : Optional.empty();
    }

    @Override
    public void put(String key, Serializable value) {
        values.opsForValue().set(versioned(key), value, ttl);
    }

    @Override
    public void invalidateAll() {
        strings.opsForValue().increment(GENERATION_KEY);
    }

    private String versioned(String key) {
        return "catalog:public:v" + generation() + ":" + key;
    }

    private long generation() {
        String current = strings.opsForValue().get(GENERATION_KEY);
        if (current != null) {
            return Long.parseLong(current);
        }
        Boolean created = strings.opsForValue().setIfAbsent(GENERATION_KEY, "1");
        if (Boolean.TRUE.equals(created)) {
            return 1L;
        }
        String raced = strings.opsForValue().get(GENERATION_KEY);
        return raced == null ? 1L : Long.parseLong(raced);
    }
}
