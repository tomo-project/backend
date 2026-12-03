package com.tomo.integration.redis;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/** 집중 세션 접속·복구 정보와 기한 목록을 원자적으로 동기화한다. */
@Component
public class FocusSessionRedisClient {
  private static final String SYNC_SCRIPT =
      """
                    local old = redis.call('GET', KEYS[4])
                    if old then
                      if string.len(old) > string.len(ARGV[1]) then return 0 end
                      if string.len(old) == string.len(ARGV[1]) and old > ARGV[1] then return 0 end
                    end
                    redis.call('SET', KEYS[4], ARGV[1])
                    redis.call('HSET', KEYS[1], 'users_id', ARGV[2], 'last_seen_at', ARGV[3],
                        'recovery_deadline_at', ARGV[4], 'event_version', ARGV[1])
                    redis.call('HDEL', KEYS[1], 'disconnected_at')
                    redis.call('ZADD', KEYS[2], ARGV[4], ARGV[6])
                    redis.call('ZADD', KEYS[3], ARGV[5], ARGV[6])
                    return 1
                    """;

  private static final String DELETE_SCRIPT =
      """
                    local old = redis.call('GET', KEYS[4])
                    if old then
                      if string.len(old) > string.len(ARGV[1]) then return 0 end
                      if string.len(old) == string.len(ARGV[1]) and old > ARGV[1] then return 0 end
                    end
                    redis.call('SET', KEYS[4], ARGV[1])
                    redis.call('DEL', KEYS[1])
                    redis.call('ZREM', KEYS[2], ARGV[2])
                    redis.call('ZREM', KEYS[3], ARGV[2])
                    return 1
                    """;

  private static final DefaultRedisScript<Long> SYNC =
      new DefaultRedisScript<>(SYNC_SCRIPT, Long.class);
  private static final DefaultRedisScript<Long> DELETE =
      new DefaultRedisScript<>(DELETE_SCRIPT, Long.class);
  private static final String RECOVERY_DEADLINES = "focus:recovery:deadlines";
  private static final String DISCONNECT_DEADLINES = "focus:disconnect:deadlines";

  private final StringRedisTemplate redisTemplate;

  /**
   * Redis 템플릿을 주입받는다.
   *
   * @param redisTemplate 문자열 Redis 템플릿
   */
  @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring이 관리하는 Redis 템플릿을 주입받는다.")
  public FocusSessionRedisClient(StringRedisTemplate redisTemplate) {
    this.redisTemplate = redisTemplate;
  }

  /**
   * Outbox 이벤트 버전이 최신일 때만 활성 세션 접속 정보를 저장한다.
   *
   * @param sessionId 집중 세션 ID
   * @param usersId 사용자 ID
   * @param lastSeenAtMillis 마지막 정상 접속 시각(epoch millis)
   * @param eventVersion MySQL 이벤트 버전
   * @return Redis에 반영되거나 같은 버전으로 재시도된 경우 true
   */
  public boolean syncSession(
      String sessionId, String usersId, long lastSeenAtMillis, String eventVersion) {
    long disconnectAt = Math.addExact(lastSeenAtMillis, 90_000L);
    long recoveryAt = Math.addExact(lastSeenAtMillis, 300_000L);
    Long result =
        redisTemplate.execute(
            SYNC,
            List.of(
                hashKey(sessionId),
                RECOVERY_DEADLINES,
                DISCONNECT_DEADLINES,
                versionKey(sessionId)),
            eventVersion,
            usersId,
            Long.toString(lastSeenAtMillis),
            Long.toString(recoveryAt),
            Long.toString(disconnectAt),
            sessionId);
    return Long.valueOf(1L).equals(result);
  }

  /**
   * 세션의 접속 정보를 삭제하되 이전 버전의 지연 이벤트로부터 삭제를 보호한다.
   *
   * @param sessionId 집중 세션 ID
   * @param eventVersion MySQL 이벤트 버전
   * @return Redis에서 반영되거나 같은 버전으로 재시도된 경우 true
   */
  public boolean deleteSession(String sessionId, String eventVersion) {
    Long result =
        redisTemplate.execute(
            DELETE,
            List.of(
                hashKey(sessionId),
                RECOVERY_DEADLINES,
                DISCONNECT_DEADLINES,
                versionKey(sessionId)),
            eventVersion,
            sessionId);
    return Long.valueOf(1L).equals(result);
  }

  private static String hashKey(String sessionId) {
    return "focus:session:{" + sessionId + "}";
  }

  private static String versionKey(String sessionId) {
    return "focus:session:version:{" + sessionId + "}";
  }
}
