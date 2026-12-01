package com.tomo.focus.service.command;

/**
 * 집중 세션 To-do 연결 입력 값.
 *
 * @param userId 인증된 사용자 ID
 * @param sessionId 집중 세션 ID
 * @param todoId 연결할 To-do ID
 */
public record LinkFocusSessionTodoCommand(String userId, String sessionId, Long todoId) {}
