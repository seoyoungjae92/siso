package com.siso.backend.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;

/**
 * 고정 윈도 카운터의 INCR와 만료 설정을 Lua 한 번으로 묶는다. 예전엔
 * increment 후 값이 1일 때만 expire를 따로 보내서, 그 사이에 연결이 끊기면
 * 만료 없는 키가 남아 그 사용자는 한도에 영원히 걸렸다. TTL이 없는 키를
 * 만나면 다시 걸어서 예전 버그로 남은 키도 스스로 풀린다. Upstash 과금
 * 기준으로도 명령 2개가 1개(EVAL)로 준다.
 */
public final class FixedWindowCounter {

    private static final Logger log = LoggerFactory.getLogger(FixedWindowCounter.class);

    static final RedisScript<Long> INCR_WITH_WINDOW = new DefaultRedisScript<>(
            "local c = redis.call('INCR', KEYS[1]) "
                    + "if c == 1 or redis.call('PTTL', KEYS[1]) < 0 then "
                    + "redis.call('PEXPIRE', KEYS[1], ARGV[1]) end "
                    + "return c",
            Long.class);

    private FixedWindowCounter() {
    }

    public static long increment(StringRedisTemplate redisTemplate, String key, Duration window) {
        Long count;
        try {
            count = redisTemplate.execute(INCR_WITH_WINDOW, List.of(key), String.valueOf(window.toMillis()));
        } catch (DataAccessException exc) {
            // Redis가 없으면 레이트리밋도 급증 탐지도 강제할 수 없다. 어뷰징
            // 방지를 포기하고 통과시키는 대신 쓰기를 거부(fail-closed)하는 건
            // 그대로 두고, 상태 코드만 500 -> 503으로 바꾼다 — 2026-12-07에
            // Upstash 무료 DB가 미사용 자동 삭제됐을 때 투표·댓글·추천·신고가
            // 전부 처리되지 않은 예외로 터져서, 사용자에겐 원인 모를 고장으로
            // 보이고 로그에도 스택트레이스만 쌓였다.
            log.warn("Redis 접근 실패로 참여 요청 거부: key={}", key, exc);
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "참여 기능을 일시적으로 사용할 수 없습니다. 잠시 후 다시 시도해주세요.",
                    exc);
        }
        return count == null ? 0L : count;
    }
}
