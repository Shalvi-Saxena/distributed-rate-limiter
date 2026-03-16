package com.shalvi.ratelimiter.service;

import com.shalvi.ratelimiter.model.RateLimitResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FixedWindowRateLimiterServiceTest {

    @Mock private StringRedisTemplate redisTemplate;
    @InjectMocks private FixedWindowRateLimiterService service;

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(service, "limit", 5L);
        ReflectionTestUtils.setField(service, "windowSizeSeconds", 60L);
    }

    @Test void shouldAllowRequestWhenUnderLimit() {
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any())).thenReturn(3L);
        RateLimitResult result = service.checkRateLimit("client-1", "/api/orders");
        assertThat(result.isAllowed()).isTrue();
        assertThat(result.getRemaining()).isEqualTo(2L);
    }

    @Test void shouldDenyRequestWhenLimitExceeded() {
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any())).thenReturn(6L);
        RateLimitResult result = service.checkRateLimit("client-1", "/api/orders");
        assertThat(result.isAllowed()).isFalse();
        assertThat(result.getRemaining()).isEqualTo(0L);
    }

    @Test void shouldAllowAtExactLimit() {
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any())).thenReturn(5L);
        RateLimitResult result = service.checkRateLimit("client-1", "/api/orders");
        assertThat(result.isAllowed()).isTrue();
        assertThat(result.getRemaining()).isEqualTo(0L);
    }

    @Test void shouldFailOpenOnRedisError() {
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any()))
                .thenThrow(new RuntimeException("Redis unavailable"));
        RateLimitResult result = service.checkRateLimit("client-1", "/api/orders");
        assertThat(result.isAllowed()).isTrue();
    }
}
