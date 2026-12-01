package com.tomo.focus.service.command;

/**
 * 집중 세션 시작 입력 값.
 *
 * @param userId 인증된 사용자 ID
 * @param focusMinutes 집중시간(분)
 * @param breakMinutes 휴식시간(분)
 * @param repeatCount 반복 횟수
 * @param todoId 연결할 To-do ID
 */
public record StartFocusSessionCommand(
    String userId, Integer focusMinutes, Integer breakMinutes, Integer repeatCount, Long todoId) {}
