package com.tomo.focus.service.model;

/**
 * To-do 연결과 별도로 커밋해야 하는 복구 기한 만료 결과.
 *
 * @param result 정상 To-do 연결 결과, 복구 기한 만료 시 null
 * @param recoveryExpired 복구 기한이 만료되었는지 여부
 */
public record FocusSessionTodoLinkOutcome(
    FocusSessionTodoLinkResult result, boolean recoveryExpired) {}
