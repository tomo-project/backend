package com.tomo.retrospective.service.model;

import java.time.LocalDateTime;

/**
 * 집중 회고 수정 시 소유권 검증과 낙관적 동시성 제어에 사용하는 기존 회고 스냅샷.
 *
 * @param recordId 집중 회고 ID
 * @param sessionId 연결된 집중 세션 ID
 * @param focusScore 기존 집중도 점수(1~5)
 * @param otherDistraction 기존 기타 방해요소
 * @param note 기존 한 줄 회고
 * @param updatedAt 조회 시점의 수정 시각(UTC)
 */
public record FocusReflectionUpdateTarget(
    Long recordId,
    String sessionId,
    int focusScore,
    String otherDistraction,
    String note,
    LocalDateTime updatedAt) {}
