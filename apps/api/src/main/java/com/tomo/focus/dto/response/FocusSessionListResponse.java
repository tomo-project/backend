package com.tomo.focus.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.service.model.FocusSessionListItemResult;
import com.tomo.focus.service.model.FocusSessionListResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 집중 세션 목록 조회 응답 DTO.
 *
 * @param session 세션 목록
 * @param page 현재 페이지 번호
 * @param size 페이지 크기
 * @param totalElements 전체 결과 수
 * @param completedCount 조회 조건 내 완료(COMPLETED) 상태 세션 수
 */
@Schema(description = "집중 세션 목록 조회 응답")
public record FocusSessionListResponse(
    @Schema(description = "세션 정보 목록", requiredMode = Schema.RequiredMode.REQUIRED)
        List<FocusSessionItemResponse> session,
    @Schema(description = "현재 페이지 번호", example = "0", requiredMode = Schema.RequiredMode.REQUIRED)
        int page,
    @Schema(description = "페이지 크기", example = "20", requiredMode = Schema.RequiredMode.REQUIRED)
        int size,
    @Schema(description = "전체 결과 수", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
        long totalElements,
    @Schema(
            description = "조회 조건 내 완료(COMPLETED) 상태 집중 세션 수",
            example = "1",
            requiredMode = Schema.RequiredMode.REQUIRED)
        long completedCount) {

  /**
   * 세션 목록을 방어적 복사하여 불변 응답으로 생성한다.
   *
   * @param session 세션 목록
   * @param page 현재 페이지 번호
   * @param size 페이지 크기
   * @param totalElements 전체 결과 수
   * @param completedCount 조회 조건 내 완료(COMPLETED) 상태 세션 수
   */
  public FocusSessionListResponse {
    session = List.copyOf(session);
  }

  /**
   * 서비스 조회 결과를 HTTP 응답으로 변환한다.
   *
   * @param result 집중 세션 목록 조회 결과
   * @return 집중 세션 목록 조회 응답
   */
  public static FocusSessionListResponse from(FocusSessionListResult result) {
    List<FocusSessionItemResponse> items =
        result.sessions().stream().map(FocusSessionItemResponse::from).toList();
    return new FocusSessionListResponse(
        items, result.page(), result.size(), result.totalElements(), result.completedCount());
  }

  /**
   * 집중 세션 목록 단건 응답 객체.
   *
   * @param sessionId 집중 세션 ID
   * @param status 처리 후 상태
   * @param focusMinutes 설정 집중시간(분)
   * @param breakMinutes 설정 휴식시간(분)
   * @param repeatCount 반복 횟수
   * @param currentCount 집중을 완료한 뽀모도로 회차 수
   * @param totalFocusMinutes 실제 총 집중 시간(분, 연장 포함)
   * @param todoTitle 연결된 To-do 제목
   * @param recordId 작성된 집중 회고 ID
   * @param reflection 학습 회고 내용
   * @param startedAt 시작 시각
   * @param endedAt 집중 세션 종료 시각
   */
  @Schema(description = "집중 세션 목록 단건 객체")
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record FocusSessionItemResponse(
      @Schema(
              description = "집중 세션 ID",
              example = "session_01J9ABCDEF",
              requiredMode = Schema.RequiredMode.REQUIRED)
          String sessionId,
      @Schema(
              description = "처리 후 상태",
              example = "COMPLETED",
              allowableValues = {"COMPLETED", "STOPPED"},
              requiredMode = Schema.RequiredMode.REQUIRED)
          FocusSessionStatus status,
      @Schema(
              description = "설정 집중시간(분)",
              example = "25",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int focusMinutes,
      @Schema(
              description = "설정 휴식시간(분)",
              example = "5",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int breakMinutes,
      @Schema(description = "반복 횟수", example = "4", requiredMode = Schema.RequiredMode.REQUIRED)
          int repeatCount,
      @Schema(
              description = "집중을 완료한 뽀모도로 회차 수",
              example = "4",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int currentCount,
      @Schema(
              description = "실제 총 집중 시간(분, 연장 포함)",
              example = "100",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int totalFocusMinutes,
      @Schema(
              description = "연결된 To-do 제목 (미연결 시 null)",
              example = "API 명세서 작성",
              nullable = true,
              requiredMode = Schema.RequiredMode.NOT_REQUIRED)
          String todoTitle,
      @Schema(
              description = "작성된 집중 회고 ID (미작성 시 null)",
              example = "1",
              nullable = true,
              requiredMode = Schema.RequiredMode.NOT_REQUIRED)
          Long recordId,
      @Schema(
              description = "학습 회고 내용 (미작성 시 null)",
              example = "집중이 잘 되었음",
              nullable = true,
              requiredMode = Schema.RequiredMode.NOT_REQUIRED)
          String reflection,
      @Schema(
              description = "시작 시각",
              example = "2026-10-13T01:00:00Z",
              requiredMode = Schema.RequiredMode.REQUIRED)
          OffsetDateTime startedAt,
      @Schema(
              description = "집중 세션 종료 시각",
              example = "2026-10-13T02:55:00Z",
              requiredMode = Schema.RequiredMode.REQUIRED)
          OffsetDateTime endedAt) {

    /**
     * 단건 조회 결과를 응답 객체로 변환한다.
     *
     * @param item 집중 세션 목록 단건 조회 결과
     * @return 단건 응답 객체
     */
    public static FocusSessionItemResponse from(FocusSessionListItemResult item) {
      return new FocusSessionItemResponse(
          item.sessionId(),
          item.status(),
          item.focusMinutes(),
          item.breakMinutes(),
          item.repeatCount(),
          item.currentCount(),
          item.totalFocusMinutes(),
          item.todoTitle(),
          item.recordId(),
          item.reflection(),
          item.startedAt(),
          item.endedAt());
    }
  }
}
