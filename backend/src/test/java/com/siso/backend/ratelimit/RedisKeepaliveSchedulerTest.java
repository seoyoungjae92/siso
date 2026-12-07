package com.siso.backend.ratelimit;

import com.siso.backend.alert.AdminAlert;
import com.siso.backend.alert.AdminAlertRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisKeepaliveSchedulerTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private AdminAlertRepository adminAlertRepository;

    private RedisKeepaliveScheduler newScheduler() {
        return new RedisKeepaliveScheduler(redisTemplate, adminAlertRepository);
    }

    @Test
    void touch_writesKeyWithTtl() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        newScheduler().touch();

        verify(valueOperations).set(eq("keepalive"), anyString(), eq(Duration.ofDays(1)));
        verify(adminAlertRepository, never()).save(any(AdminAlert.class));
    }

    @Test
    void redisUnavailable_raisesAlertInsteadOfPropagating() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        doThrow(new RedisConnectionFailureException("Unable to connect to Redis"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));

        // 스케줄러가 예외를 밖으로 던지면 Spring 스케줄러 스레드가 다음
        // 주기까지 아무 기록도 안 남기고 끝난다 — 삼켜서 알림으로 바꾼다.
        newScheduler().touch();

        verify(adminAlertRepository).save(any(AdminAlert.class));
    }
}
