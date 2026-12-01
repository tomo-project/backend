package com.tomo.focus.repository;

import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import java.time.LocalDateTime;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 집중 세션 저장과 조회를 제공한다. */
public interface FocusSessionRepository extends JpaRepository<FocusSession, String> {
  /**
   * 사용자의 활성 집중 세션이 있는지 확인한다.
   *
   * @param userId 사용자 식별자
   * @param statuses 활성 상태 목록
   * @return 활성 집중 세션 존재 여부
   */
  boolean existsByUserIdAndStatusIn(String userId, Collection<FocusSessionStatus> statuses);

  /**
   * 종료되지 않은 집중 세션의 To-do 연결을 변경한다.
   *
   * @param sessionId 집중 세션 ID
   * @param userId 세션 소유 사용자 ID
   * @param todoId 연결할 To-do ID
   * @param updatedAt 변경 시각(UTC)
   * @param terminalStatuses 종료 상태 목록
   * @return 변경된 행 수
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update FocusSession s set s.todoId = :todoId, s.updatedAt = :updatedAt "
          + "where s.id = :sessionId and s.userId = :userId "
          + "and s.status not in :terminalStatuses")
  int updateTodoId(
      @Param("sessionId") String sessionId,
      @Param("userId") String userId,
      @Param("todoId") Long todoId,
      @Param("updatedAt") LocalDateTime updatedAt,
      @Param("terminalStatuses") Collection<FocusSessionStatus> terminalStatuses);
}
