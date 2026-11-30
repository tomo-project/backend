package com.tomo.todo.service.query;

import com.tomo.todo.service.model.TodoListSort;
import com.tomo.todo.service.model.TodoListStatus;
import com.tomo.todo.service.model.TodoReminderFilter;
import java.time.LocalDate;

/**
 * To-do 목록 조회 유스케이스 조건.
 *
 * @param userId 인증된 사용자 ID
 * @param date 조회 날짜 (선택)
 * @param status 상태 필터 (선택: TODAY, EXPECTED)
 * @param sort 정렬 기준 (선택: ESTIMATED_MINUTES, PRIORITY)
 * @param filter 알림 설정 여부 필터 (선택: REMINDER, NO_REMINDER)
 * @param page 페이지 번호 (0부터 시작, 미전달 시 null)
 * @param size 페이지 크기 (1 이상, 미전달 시 null)
 */
public record TodoListQuery(
    String userId,
    LocalDate date,
    TodoListStatus status,
    TodoListSort sort,
    TodoReminderFilter filter,
    Integer page,
    Integer size) {}
