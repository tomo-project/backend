package com.tomo.focus.service.command;

/**
 * 집중 세션 시간 연장 입력 값.
 *
 * @param userId 요청 사용자 ID
 * @param sessionId 집중 세션 ID
 * @param extensionMinute 연장 시간(분)
 */
public record ExtendFocusSessionCommand(String userId, String sessionId, Integer extensionMinute) {}
