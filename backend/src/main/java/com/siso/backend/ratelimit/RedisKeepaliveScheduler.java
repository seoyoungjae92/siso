package com.siso.backend.ratelimit;

import com.siso.backend.alert.AdminAlert;
import com.siso.backend.alert.AdminAlertRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Redis를 주기적으로 한 번 건드린다. Upstash 무료 티어는 14일간 사용이
 * 없으면 DB를 자동 삭제하는데, Redis를 쓰는 코드는 레이트리미터와 급증
 * 탐지뿐이고 둘 다 쓰기 요청(투표·댓글·추천·신고)에서만 호출된다 —
 * 방문자가 없는 동안엔 읽기 트래픽이 아무리 있어도 Redis 명령이 0건이라
 * 2026-12-07에 실제로 삭제됐고, 그 뒤 모든 참여 기능이 막혔다.
 *
 * 겸사겸사 장애 조기 감지 역할도 한다 — 이게 없으면 Redis가 죽어도
 * 다음 방문자가 투표를 시도할 때까지 아무도 모른다.
 */
@Component
public class RedisKeepaliveScheduler {

    private static final Logger log = LoggerFactory.getLogger(RedisKeepaliveScheduler.class);

    private static final String KEEPALIVE_KEY = "keepalive";

    private final StringRedisTemplate redisTemplate;
    private final AdminAlertRepository adminAlertRepository;

    public RedisKeepaliveScheduler(
            StringRedisTemplate redisTemplate, AdminAlertRepository adminAlertRepository) {
        this.redisTemplate = redisTemplate;
        this.adminAlertRepository = adminAlertRepository;
    }

    // 하한선은 Upstash의 14일이라 6시간이면 넉넉하다. 간격을 짧게 잡아도
    // 과금 기준(명령 수)에선 무의미한 양이지만, 굳이 자주 돌릴 이유도 없다.
    @Scheduled(fixedRateString = "${app.ratelimit.redis-keepalive-interval-ms:21600000}")
    public void touch() {
        try {
            redisTemplate.opsForValue()
                    .set(KEEPALIVE_KEY, OffsetDateTime.now().toString(), Duration.ofDays(1));
        } catch (DataAccessException exc) {
            log.error("Redis keepalive 실패 — 투표·댓글·추천·신고가 전부 막힌 상태일 수 있다", exc);
            adminAlertRepository.save(new AdminAlert(
                    "redis_unavailable",
                    Map.of("error", String.valueOf(exc.getMessage())),
                    OffsetDateTime.now()));
        }
    }
}
