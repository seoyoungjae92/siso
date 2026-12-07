package com.siso.backend.ratelimit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FixedWindowCounterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Test
    void redisUnavailable_rejectsWithServiceUnavailable() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any()))
                .thenThrow(new RedisConnectionFailureException("Unable to connect to Redis"));

        assertThatThrownBy(() -> FixedWindowCounter.increment(redisTemplate, "k", Duration.ofMinutes(1)))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(exc -> ((ResponseStatusException) exc).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    // Redis 장애가 "요청이 너무 많다"(429)로 둔갑하면 사용자는 기다리면
    // 풀린다고 오해하고, 운영자는 어뷰징으로 오해한다.
    @Test
    void redisUnavailable_isNotReportedAsRateLimited() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any()))
                .thenThrow(new RedisConnectionFailureException("Unable to connect to Redis"));

        assertThatThrownBy(() -> new RateLimiter(redisTemplate).checkOrThrow("vote", UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(exc -> ((ResponseStatusException) exc).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void nullReply_countsAsZero() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any())).thenReturn(null);

        assertThat(FixedWindowCounter.increment(redisTemplate, "k", Duration.ofMinutes(1))).isZero();
    }
}
