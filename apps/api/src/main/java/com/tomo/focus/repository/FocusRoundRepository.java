package com.tomo.focus.repository;

import com.tomo.focus.entity.FocusRound;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 집중 세션 회차 저장과 조회를 제공한다. */
public interface FocusRoundRepository extends JpaRepository<FocusRound, Long> {
  /**
   * 집중 세션의 회차를 순서대로 조회한다.
   *
   * @param sessionId 집중 세션 ID
   * @return 회차 번호 오름차순의 회차 목록
   */
  List<FocusRound> findAllBySessionIdOrderByRoundNoAsc(String sessionId);

  /**
   * 집중 완료 시각을 기록한다.
   *
   * @param roundId 회차 ID
   * @param completedAt 집중 완료 시각(UTC)
   * @return 갱신된 행 수
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update FocusRound r set r.focusCompletedAt = :completedAt "
          + "where r.id = :roundId and r.focusCompletedAt is null")
  int markFocusCompleted(
      @Param("roundId") Long roundId, @Param("completedAt") LocalDateTime completedAt);

  /**
   * 회차 종료 시각을 기록한다.
   *
   * @param roundId 회차 ID
   * @param endedAt 회차 종료 시각(UTC)
   * @return 갱신된 행 수
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update FocusRound r set r.endedAt = :endedAt "
          + "where r.id = :roundId and r.endedAt is null")
  int markEnded(@Param("roundId") Long roundId, @Param("endedAt") LocalDateTime endedAt);
}
