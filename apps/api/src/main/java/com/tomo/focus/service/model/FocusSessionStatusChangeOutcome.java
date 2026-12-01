package com.tomo.focus.service.model;

/**
 * 상태 변경과 별도로 커밋해야 하는 복구 기한 만료 결과.
 *
 * @param result 정상 상태 변경 결과, 복구 기한 만료 시 null
 * @param recoveryExpired 복구 기한이 만료되었는지 여부
 */
public record FocusSessionStatusChangeOutcome(
    FocusSessionStatusChangeResult result, boolean recoveryExpired) {}
