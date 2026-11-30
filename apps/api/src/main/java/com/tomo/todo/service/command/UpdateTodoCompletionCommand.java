package com.tomo.todo.service.command;

/**
 * To-do 완료 상태 변경 유스케이스 입력 값.
 *
 * @param userId 인증된 사용자 ID
 * @param todoId 상태를 변경할 To-do ID
 * @param isCompleted 변경할 완료 여부
 */
public record UpdateTodoCompletionCommand(String userId, Long todoId, Boolean isCompleted) {}
