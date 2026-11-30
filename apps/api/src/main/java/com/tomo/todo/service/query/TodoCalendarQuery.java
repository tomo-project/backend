package com.tomo.todo.service.query;

import java.time.LocalDate;

/**
 * 캘린더 조회 유스케이스 조건.
 *
 * @param userId 인증된 사용자 ID
 * @param startDate 조회 시작일
 * @param endDate 조회 종료일
 */
public record TodoCalendarQuery(String userId, LocalDate startDate, LocalDate endDate) {}
