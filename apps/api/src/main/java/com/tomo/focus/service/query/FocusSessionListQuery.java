package com.tomo.focus.service.query;

import com.tomo.focus.service.model.FocusSessionPeriod;
import java.time.LocalDate;

/**
 * 집중 세션 목록 조회 조건.
 *
 * @param userId 인증된 사용자 ID
 * @param period 조회 기간 단위 (DAY, WEEK, MONTH)
 * @param date 조회할 기간에 포함되는 기준일 (미전달 시 오늘)
 * @param page 페이지 번호(0부터 시작, 미전달 시 0)
 * @param size 페이지 크기 (미전달 시 20)
 */
public record FocusSessionListQuery(
    String userId, FocusSessionPeriod period, LocalDate date, Integer page, Integer size) {}
