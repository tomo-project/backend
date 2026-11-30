package com.tomo.todo.repository;

import com.tomo.todo.entity.Todo;
import com.tomo.todo.entity.TodoPriority;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** To-do 저장과 조회를 제공한다. */
public interface TodoRepository extends JpaRepository<Todo, Long> {
  /**
   * 삭제되지 않은 To-do를 조회한다. 소유권은 호출 측에서 별도로 검증한다.
   *
   * @param id To-do 식별자
   * @return 삭제되지 않은 To-do
   */
  Optional<Todo> findByIdAndDeletedAtIsNull(Long id);

  /**
   * 사용자 소유의 삭제되지 않은 To-do를 조회한다.
   *
   * @param id To-do 식별자
   * @param userId 소유자 식별자
   * @return 조건에 맞는 To-do
   */
  Optional<Todo> findByIdAndUserIdAndDeletedAtIsNull(Long id, String userId);

  /**
   * 소유자와 직전 수정 시각이 일치하고 삭제되지 않은 To-do의 정보를 갱신한다.
   *
   * @param todoId To-do 식별자
   * @param userId 소유자 식별자
   * @param previousUpdatedAt 수정 전 수정 시각(UTC)
   * @param title 변경할 제목
   * @param categoryName 변경할 카테고리 이름
   * @param priority 변경할 우선순위
   * @param dueDate 변경할 마감일
   * @param estimatedMinutes 변경할 예상 학습시간(분)
   * @param reminderAt 변경할 알림 시각(UTC)
   * @param updatedAt 새 수정 시각(UTC)
   * @return 갱신된 DB 행 수
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update Todo t set t.title = :title, t.categoryName = :categoryName, "
          + "t.priority = :priority, t.dueDate = :dueDate, "
          + "t.estimatedMinutes = :estimatedMinutes, t.reminderAt = :reminderAt, "
          + "t.updatedAt = :updatedAt "
          + "where t.id = :todoId and t.userId = :userId "
          + "and t.deletedAt is null and t.updatedAt = :previousUpdatedAt")
  int updateTodo(
      @Param("todoId") Long todoId,
      @Param("userId") String userId,
      @Param("previousUpdatedAt") LocalDateTime previousUpdatedAt,
      @Param("title") String title,
      @Param("categoryName") String categoryName,
      @Param("priority") TodoPriority priority,
      @Param("dueDate") LocalDate dueDate,
      @Param("estimatedMinutes") int estimatedMinutes,
      @Param("reminderAt") LocalDateTime reminderAt,
      @Param("updatedAt") LocalDateTime updatedAt);
}
