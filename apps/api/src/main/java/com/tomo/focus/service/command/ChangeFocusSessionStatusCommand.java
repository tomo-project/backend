package com.tomo.focus.service.command;

import com.tomo.focus.entity.FocusSessionAction;

/**
 * 집중 세션 상태 변경 입력 값.
 *
 * @param userId 요청 사용자 ID
 * @param sessionId 집중 세션 ID
 * @param action 요청 동작
 */
public record ChangeFocusSessionStatusCommand(
    String userId, String sessionId, FocusSessionAction action) {}
