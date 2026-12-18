package com.tomo.focus.controller.docs;

import com.tomo.common.openapi.OpenApiConfig;
import com.tomo.common.response.CommonResponse;
import com.tomo.common.response.ErrorResponse;
import com.tomo.focus.dto.request.FocusSessionExtensionRequest;
import com.tomo.focus.dto.request.FocusSessionStartRequest;
import com.tomo.focus.dto.request.FocusSessionStatusUpdateRequest;
import com.tomo.focus.dto.request.FocusSessionTodoLinkRequest;
import com.tomo.focus.dto.response.FocusSessionActiveResponse;
import com.tomo.focus.dto.response.FocusSessionDetailResponse;
import com.tomo.focus.dto.response.FocusSessionListResponse;
import com.tomo.focus.dto.response.FocusSessionStartResponse;
import com.tomo.focus.dto.response.FocusSessionStatusUpdateResponse;
import com.tomo.focus.dto.response.FocusSessionTodoLinkResponse;
import com.tomo.focus.service.model.FocusSessionPeriod;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.http.MediaType;

/** 집중 세션 API 명세. */
@Tag(name = "Focus Session", description = "개인 집중 세션 관리 API")
public interface FocusApiDocs {
  /**
   * 인증된 사용자의 활성 집중 세션을 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param request HTTP 요청
   * @return 활성 집중 세션과 서버 시각 또는 session이 null인 응답
   */
  @Operation(
      summary = "활성 세션 조회",
      description =
          """
          Access Token으로 인증된 사용자 본인의 활성 집중 세션을 조회합니다.

          ### 요청 조건
          - `GET /api/v1/focus-sessions/active`로 요청하며 `Authorization: Bearer {accessToken}` 헤더가 필요하고 Path·Query·Request Body는 없습니다.

          ### 처리 기준
          - MySQL 원본 상태와 복구 기한을 사용자 행 → 세션 행 잠금 순서로 검증합니다.
          - 활성 상태는 `FOCUSING`, `PAUSED`, `RESTING`, `AWAITING_EXTENSION`이며 `COMPLETED`, `STOPPED` 세션은 반환하지 않습니다.
          - 마지막 정상 접속 확인 시각부터 300초 미만인 경우에만 복구를 허용하고, 300초 이상 경과한 세션은 마지막 정상 확인 시각 기준으로 만료 정산 및 삭제 Outbox 기록 후 `data.session: null`을 반환합니다.
          - 정상 조회 시 경과한 단계 전환을 예정 경계 시각 기준으로 반영하고 `last_seen_at`, `event_version` 및 Transactional Outbox를 동일 트랜잭션에 저장하며 단순 접속 확인만 발생한 경우 `updated_at`은 유지합니다.
          - MySQL 및 Outbox 커밋 성공 시 Redis 동기화 실패와 무관하게 성공 응답을 반환하며 Redis 동기화는 Outbox 작업으로 비동기 재시도합니다.

          ### 응답 및 프론트 연동
          - 활성 세션이 없는 것은 오류가 아니며 `200 OK`와 `data.session: null`로 응답합니다.
          - `currentCycle`은 1부터 시작해 휴식 중에도 직전 집중 회차를 유지하고, `totalCycles`는 `repeatCount`와 같으며 `remainingCycles`는 현재 회차를 포함한 미완료 회차 수입니다.
          - `AWAITING_EXTENSION`에서는 `currentCycle`=`totalCycles`=`repeatCount`, `remainingCycles`=0, `phaseRemainingSeconds`=0, `phaseEndsAt`=`null`이며 연장 집중 중에도 기본 회차 수는 변경하지 않고 `remainingCycles`=0을 유지합니다.
          - `PAUSED`에서는 잔여 초를 고정하고 `phaseEndsAt`을 `null`로 반환합니다.
          - `todoId`, `todoTitle`, `categoryName`은 세션에 연결된 To-do 정보를 반환하며, 연결된 To-do가 없으면 모두 `null`이고 카테고리가 미지정·삭제된 경우에는 `categoryName`만 `null`입니다.
          - 날짜·시간은 ISO 8601 형식으로 반환하며 서버 저장 기준은 UTC입니다.

          ### 오류 코드
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 FOCUS_SESSION_VIEW_FORBIDDEN`: 활성 집중 세션을 조회할 권한이 없는 경우
          - `500 INTERNAL_SERVER_ERROR`: MySQL 또는 Outbox 저장 실패 등 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "활성 집중 세션 조회 성공",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples = {
                  @ExampleObject(
                      name = "활성 세션 있음",
                      value =
                          """
                          {
                            "success": true,
                            "data": {
                              "session": {
                                "sessionId": "session_01J9ABCDEF",
                                "status": "FOCUSING",
                                "focusMinutes": 25,
                                "breakMinutes": 5,
                                "repeatCount": 4,
                                "currentCycle": 1,
                                "totalCycles": 4,
                                "remainingCycles": 4,
                                "phaseRemainingSeconds": 900,
                                "phaseEndsAt": "2026-10-13T10:25:00Z",
                                "startedAt": "2026-10-13T10:00:00Z",
                                "todoId": 12,
                                "todoTitle": "API 명세서 작성",
                                "categoryName": "백엔드"
                              },
                              "serverTime": "2026-10-13T10:10:00Z"
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-13T10:10:00Z"
                            }
                          }
                          """),
                  @ExampleObject(
                      name = "활성 세션 없음",
                      value =
                          """
                          {
                            "success": true,
                            "data": {
                              "session": null
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-13T10:10:00Z"
                            }
                          }
                          """)
                })),
    @ApiResponse(
        responseCode = "401",
        description = "Access Token이 없거나 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_ACCESS_TOKEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_ACCESS_TOKEN",
                                "message": "accessToken이 없거나 형식이 올바르지 않거나 만료·폐기되었습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T10:10:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "403",
        description = "활성 집중 세션을 조회할 권한이 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_VIEW_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_VIEW_FORBIDDEN",
                                "message": "활성 집중 세션을 조회할 권한이 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T10:10:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "500",
        description = "서버 내부 오류",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INTERNAL_SERVER_ERROR",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INTERNAL_SERVER_ERROR",
                                "message": "서버 처리 중 오류가 발생했습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T10:10:00Z"
                              }
                            }
                            """)))
  })
  CommonResponse<FocusSessionActiveResponse> getActiveFocusSession(
      @Parameter(hidden = true) String userId,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 인증된 사용자의 기간 내 종료된 집중 세션 목록을 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param period 조회 기간 단위 (DAY, WEEK, MONTH). todoId가 있을 때 생략하면 전체 기간 조회
   * @param date 조회할 기간에 포함되는 기준일 (미전달 시 오늘)
   * @param todoId 특정 To-do에 연결된 세션만 조회할 To-do ID (선택)
   * @param page 페이지 번호(0부터 시작, 미전달 시 0)
   * @param size 페이지 크기 (미전달 시 20)
   * @param request HTTP 요청
   * @return 집중 세션 목록 페이지 응답
   */
  @Operation(
      summary = "집중 세션 목록 조회",
      description =
          """
          Access Token으로 인증된 사용자의 기간 내 종료된 집중 세션 목록을 페이지네이션으로 조회합니다.

          ### 요청 조건
          - `GET /api/v1/focus-sessions/sessionList`로 요청하며 `Authorization: Bearer {accessToken}` 헤더가 필요하고 Request Body는 없습니다.
          - `period` (Query, 조건부 필수): 조회 기간 단위이며 `DAY`(일), `WEEK`(주), `MONTH`(월) 중 하나여야 하고 `todoId` 없이 생략할 수 없습니다.
          - `date` (Query, 선택): 조회할 기간에 포함되는 기준일(`YYYY-MM-DD`, KST 기준)이며 `period` 지정 시 미전달이면 서버 기준 오늘 날짜를 사용하고 `period` 없이 단독 전달할 수 없습니다.
          - `todoId` (Query, 선택): 특정 To-do에 연결된 종료 세션만 필터링할 양의 정수 ID이며 `period` 없이 전달하면 해당 To-do의 전체 기간 세션을 조회합니다.
          - `page` (Query, 선택): `0`부터 시작하는 페이지 번호로 미전달 시 `0`이며 음수는 허용하지 않습니다.
          - `size` (Query, 선택): 페이지 크기로 미전달 시 `20`이며 `1` 이상의 정수여야 합니다.

          ### 처리 기준
          - 종료된 상태(`COMPLETED`, `STOPPED`)의 본인 세션만 조회하며 진행 중인 활성 세션은 `GET /api/v1/focus-sessions/active`에서 조회합니다.
          - 기간 경계는 한국 표준시(`Asia/Seoul`) 기준 `startedAt`으로 계산하며 `WEEK`는 기준일이 속한 월요일~일요일(ISO-8601)을 조회합니다.
          - 정렬 순서는 최신 시작 시각 내림차순(`startedAt DESC`)입니다.
          - `currentCount`는 집중을 끝까지 완료한 뽀모도로 회차 수(`focus_completed_at`이 기록된 회차 수)를 반환하며 집중 도중 중단된 회차는 포함하지 않습니다.
          - `totalFocusMinutes`는 연장 집중을 포함한 닫힌 `FOCUS` 시간 구간의 합계를 분 단위로 내림 계산하며 `BREAK`와 `PAUSE`는 제외합니다.

          ### 응답 및 프론트 연동
          - HTTP 200 응답의 `data`에 `session` 배열, `page`, `size`, `totalElements`, `completedCount`가 포함되며 조회 결과가 없으면 빈 배열과 `totalElements: 0`, `completedCount: 0`을 반환합니다.
          - `totalElements`는 조회 조건 내 `COMPLETED`·`STOPPED` 전체 종료 세션 수이며, `completedCount`는 페이지 크기와 무관하게 조회 조건 내 `COMPLETED` 상태 세션만 집계한 총 개수입니다.
          - `todoTitle`은 연결된 To-do의 제목을 반환하고 세션 종료 후 삭제된 To-do도 당시 제목을 유지하며 연결된 To-do가 없으면 `null`입니다.
          - `recordId`는 세션에 작성된 집중 회고 ID로 미작성 시 `null`이며 회고가 존재하면 한 줄 회고(`reflection`)가 비어 있어도 `recordId`를 반환합니다.
          - `reflection`은 세션에 작성된 한 줄 회고 내용이며 미작성 시 `null`입니다.
          - `endedAt`은 세션이 `COMPLETED` 또는 `STOPPED` 상태로 최종 종료된 시각을 반환하며 날짜·시간은 UTC 기준 ISO 8601 형식입니다.

          ### 오류 코드
          - `400 INVALID_REQUEST`: `period`와 `todoId`가 모두 누락된 경우, 허용되지 않은 `period`, `period` 없이 `date`만 전달한 경우, 0 이하 `todoId`, `date` 형식 오류, 음수 `page` 또는 0 이하 `size`
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "집중 세션 목록 조회 성공",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples = {
                  @ExampleObject(
                      name = "집중 세션 목록 있음",
                      value =
                          """
                          {
                            "success": true,
                            "data": {
                              "session": [
                                {
                                  "sessionId": "session_01J9ABCDEF",
                                  "status": "COMPLETED",
                                  "focusMinutes": 25,
                                  "breakMinutes": 5,
                                  "repeatCount": 4,
                                  "currentCount": 4,
                                  "totalFocusMinutes": 100,
                                  "todoTitle": "API 명세서 작성",
                                  "recordId": 1,
                                  "reflection": "집중이 잘 되었음",
                                  "startedAt": "2026-10-13T01:00:00Z",
                                  "endedAt": "2026-10-13T02:55:00Z"
                                }
                              ],
                              "page": 0,
                              "size": 20,
                              "totalElements": 1,
                              "completedCount": 1
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-13T03:00:00Z"
                            }
                          }
                          """),
                  @ExampleObject(
                      name = "조회 결과 없음",
                      value =
                          """
                          {
                            "success": true,
                            "data": {
                              "session": [],
                              "page": 0,
                              "size": 20,
                              "totalElements": 0,
                              "completedCount": 0
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-13T03:00:00Z"
                            }
                          }
                          """)
                })),
    @ApiResponse(
        responseCode = "400",
        description = "요청 파라미터가 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_REQUEST",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_REQUEST",
                                "message": "요청 필드 또는 도메인 검증 조건이 올바르지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T03:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "401",
        description = "Access Token이 없거나 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_ACCESS_TOKEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_ACCESS_TOKEN",
                                "message": "accessToken이 없거나 형식이 올바르지 않거나 만료·폐기되었습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T03:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "500",
        description = "서버 내부 오류",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INTERNAL_SERVER_ERROR",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INTERNAL_SERVER_ERROR",
                                "message": "서버 처리 중 오류가 발생했습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T03:00:00Z"
                              }
                            }
                            """)))
  })
  CommonResponse<FocusSessionListResponse> getFocusSessionList(
      @Parameter(hidden = true) String userId,
      @Parameter(
              description = "조회 기간 단위 (DAY, WEEK, MONTH, todoId 전달 시 생략 가능)",
              example = "WEEK",
              required = false)
          FocusSessionPeriod period,
      @Parameter(
              description = "조회할 기간에 포함되는 기준일 (미전달 시 오늘, KST 기준)",
              example = "2026-10-13",
              required = false)
          LocalDate date,
      @Parameter(
              description = "특정 To-do에 연결된 세션만 조회할 To-do ID (1 이상의 정수)",
              example = "12",
              required = false)
          Long todoId,
      @Parameter(description = "페이지 번호 (0부터 시작, 기본값 0)", example = "0", required = false)
          Integer page,
      @Parameter(description = "페이지 크기 (기본값 20)", example = "20", required = false) Integer size,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 인증된 사용자의 종료된 집중 세션 상세 결과를 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param request HTTP 요청
   * @return 집중 세션 상세 조회 응답
   */
  @Operation(
      summary = "집중 세션 상세 조회",
      description =
          """
          Access Token으로 인증된 사용자 본인의 종료된 집중 세션 상세 결과를 조회합니다.

          ### 요청 조건
          - `GET /api/v1/focus-sessions/sessionList/{sessionId}`로 요청하며 `Authorization: Bearer {accessToken}` 헤더가 필요하고 Query Parameter와 Request Body는 없습니다.
          - `sessionId` (Path, 필수): `session_` 접두사와 영숫자·`_`·`-`로 구성된 최대 43자 문자열이어야 하며 형식이 올바르지 않으면 `400 INVALID_SESSION_ID`를 반환합니다.

          ### 처리 기준
          - 대상 세션이 존재하지 않으면 `404 FOCUS_SESSION_NOT_FOUND`를 반환하고 본인 소유가 아닌 세션은 `403 FOCUS_SESSION_RECORD_VIEW_FORBIDDEN`을 반환합니다.
          - 종료 상태(`COMPLETED`, `STOPPED`)의 세션만 조회할 수 있으며 아직 종료되지 않은 세션(`FOCUSING`, `PAUSED`, `RESTING`, `AWAITING_EXTENSION`)은 `409 FOCUS_SESSION_RECORD_NOT_READY`를 반환합니다.
          - `currentCount`는 집중을 끝까지 완료한 뽀모도로 회차 수(`focus_completed_at`이 기록된 회차 수)를 반환하며 집중 도중 중단된 회차는 완료 횟수에 포함하지 않습니다.
          - `totalFocusMinutes`, `totalPausedMinutes`, `totalBreakMinutes`는 각각 닫힌 `FOCUS`(연장 포함), `PAUSE`, `BREAK` 시간 구간의 합계를 분 단위로 내림 계산합니다.

          ### 응답 및 프론트 연동
          - `todoId`와 `todoTitle`은 연결된 To-do 정보를 반환하고 Soft Delete된 To-do도 삭제 이전 ID·제목을 유지하며 연결된 To-do가 없으면 모두 `null`을 반환합니다.
          - `recordId`는 세션에 작성된 집중 회고 ID를 반환하며 회고가 아직 작성되지 않았으면 `null`을 반환합니다.
          - `endedAt`은 세션이 `COMPLETED` 또는 `STOPPED` 상태로 최종 전환된 시각(`focus_sessions.updated_at`)을 반환하며 날짜·시간은 UTC 기준 ISO 8601 형식입니다.

          ### 오류 코드
          - `400 INVALID_SESSION_ID`: `sessionId`가 올바르지 않거나 유효한 ID 형식이 아닌 경우
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 FOCUS_SESSION_RECORD_VIEW_FORBIDDEN`: 다른 사용자의 집중 세션 결과를 조회하려는 경우
          - `404 FOCUS_SESSION_NOT_FOUND`: 요청한 집중 세션이 존재하지 않는 경우
          - `409 FOCUS_SESSION_RECORD_NOT_READY`: 집중 세션이 아직 종료되지 않아 결과를 조회할 수 없는 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "집중 세션 상세 조회 성공",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples =
                    @ExampleObject(
                        name = "집중 세션 상세 조회 성공",
                        value =
                            """
                            {
                              "success": true,
                              "data": {
                                "sessionId": "session_01J9ABCDEF",
                                "status": "COMPLETED",
                                "focusMinutes": 25,
                                "breakMinutes": 5,
                                "repeatCount": 4,
                                "currentCount": 4,
                                "totalFocusMinutes": 100,
                                "totalPausedMinutes": 10,
                                "totalBreakMinutes": 15,
                                "todoId": 12,
                                "todoTitle": "API 명세서 작성",
                                "recordId": 1,
                                "startedAt": "2026-10-06T01:00:00Z",
                                "endedAt": "2026-10-06T03:05:00Z"
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T03:05:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "400",
        description = "sessionId 형식이 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_SESSION_ID",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_SESSION_ID",
                                "message": "sessionId가 올바르지 않거나 유효한 ID 형식이 아닙니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T03:05:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "401",
        description = "Access Token이 없거나 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_ACCESS_TOKEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_ACCESS_TOKEN",
                                "message": "accessToken이 없거나 형식이 올바르지 않거나 만료·폐기되었습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T03:05:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "403",
        description = "다른 사용자의 집중 세션 결과를 조회할 권한이 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_RECORD_VIEW_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_RECORD_VIEW_FORBIDDEN",
                                "message": "다른 사용자의 집중 세션 결과를 조회할 수 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T03:05:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "404",
        description = "요청한 집중 세션이 존재하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_NOT_FOUND",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_NOT_FOUND",
                                "message": "요청한 집중 세션이 존재하지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T03:05:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "409",
        description = "집중 세션이 종료되지 않아 결과를 조회할 수 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_RECORD_NOT_READY",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_RECORD_NOT_READY",
                                "message": "집중 세션이 종료되지 않아 결과를 조회할 수 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T03:05:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "500",
        description = "서버 내부 오류",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INTERNAL_SERVER_ERROR",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INTERNAL_SERVER_ERROR",
                                "message": "서버 처리 중 오류가 발생했습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T03:05:00Z"
                              }
                            }
                            """)))
  })
  CommonResponse<FocusSessionDetailResponse> getFocusSessionDetail(
      @Parameter(hidden = true) String userId,
      @Parameter(description = "집중 세션 ID", example = "session_01J9ABCDEF", required = true)
          String sessionId,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 집중 세션을 시작한다.
   *
   * @param userId 인증된 사용자 ID
   * @param requestBody 집중 세션 설정
   * @param request HTTP 요청
   * @return 생성된 집중 세션 ID
   */
  @Operation(
      summary = "집중 세션 시작",
      description =
          """
          Access Token으로 인증된 사용자의 집중 세션을 시작합니다.

          ### 요청 조건
          - `POST /api/v1/focus-sessions`로 요청하며 `Authorization: Bearer {accessToken}` 헤더와 `Content-Type: application/json`이 필요하고 Path·Query 입력값은 없습니다.
          - 사용자 ID는 인증된 Access Token에서 확인합니다.
          - `focusMinutes`: 집중시간(분)으로 필수값이며 초 단위 저장을 위해 `1` 이상 `35,791,394` 이하의 정수여야 합니다.
          - `breakMinutes`: 휴식시간(분)으로 필수값이며 초 단위 저장을 위해 `0` 이상 `35,791,394` 이하의 정수여야 합니다.
          - `repeatCount`: 반복 횟수로 필수값이며 `1` 이상의 정수여야 합니다.
          - `todoId`: 연결할 To-do ID로 선택값이며 전달 시 `1` 이상의 정수여야 하고 생략하거나 `null`이면 To-do를 연결하지 않습니다.
          - 요청 본문이 없거나 필수값 누락·형식 오류·범위 위반이 있으면 `400 INVALID_REQUEST`를 반환합니다.

          ### 처리 기준
          - 집중시간과 휴식시간은 분 단위 요청값을 초 단위로 변환해 저장합니다.
          - `todoId`가 전달되면 해당 To-do가 삭제되지 않은 상태로 존재하고 인증된 사용자 소유인지 확인합니다.
          - 사용자는 동시에 하나의 활성 집중 세션만 가질 수 있으며 세션 생성 처리는 사용자별로 직렬화되어 기존 활성 세션이 있으면 생성을 거부합니다.
          - 세션 ID는 `session_` 접두사와 UUID를 사용한 문자열로 기본 키에 저장하며 시작 시각은 서버 UTC 기준으로 기록합니다.

          ### 응답 및 프론트 연동
          - HTTP 200 응답으로 `success`, `data.sessionId`, `meta.requestId`, `meta.timestamp`를 반환합니다.
          - 반환된 `sessionId`를 이후 집중 세션 조회·상태 변경·연장·To-do 연결 요청에 사용합니다.

          ### 오류 코드
          - `400 INVALID_REQUEST`: 요청 본문 누락, 필수 필드 누락, 숫자 형식 오류 또는 허용 범위 위반
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 FOCUS_SESSION_CREATE_FORBIDDEN`: 집중 세션 생성 권한이 없는 경우
          - `403 TODO_ACCESS_FORBIDDEN`: 다른 사용자가 등록한 To-do를 연결하려는 경우
          - `404 TODO_NOT_FOUND`: 요청한 To-do가 존재하지 않거나 삭제된 경우
          - `409 FOCUS_SESSION_ALREADY_ACTIVE`: 이미 진행 중인 집중 세션이 있는 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
      requestBody =
          @RequestBody(
              description = "집중 세션 시작 요청 본문",
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = FocusSessionStartRequest.class),
                      examples =
                          @ExampleObject(
                              name = "집중 세션 시작 요청",
                              value =
                                  """
                                  {
                                    "focusMinutes": 25,
                                    "breakMinutes": 5,
                                    "repeatCount": 4,
                                    "todoId": 1
                                  }
                                  """))))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "집중 세션 시작 성공",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples =
                    @ExampleObject(
                        name = "집중 세션 시작 성공",
                        value =
                            """
                            {
                              "success": true,
                              "data": {
                                "sessionId": "session_550e8400e29b41d4a716446655440000"
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "400",
        description = "요청 필드 또는 도메인 검증 실패",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_REQUEST",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_REQUEST",
                                "message": "요청 필드 또는 도메인 검증 조건이 올바르지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "401",
        description = "Access Token이 없거나 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_ACCESS_TOKEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_ACCESS_TOKEN",
                                "message": "accessToken이 없거나 형식이 올바르지 않거나 만료·폐기되었습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "403",
        description = "집중 세션 생성 권한이 없거나 연결한 To-do에 접근할 수 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples = {
                  @ExampleObject(
                      name = "FOCUS_SESSION_CREATE_FORBIDDEN",
                      summary = "집중 세션 생성 권한 없음",
                      value =
                          """
                          {
                            "success": false,
                            "error": {
                              "code": "FOCUS_SESSION_CREATE_FORBIDDEN",
                              "message": "집중 세션을 생성할 권한이 없습니다."
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-06T10:00:00Z"
                            }
                          }
                          """),
                  @ExampleObject(
                      name = "TODO_ACCESS_FORBIDDEN",
                      summary = "To-do 접근 권한 없음",
                      value =
                          """
                          {
                            "success": false,
                            "error": {
                              "code": "TODO_ACCESS_FORBIDDEN",
                              "message": "다른 사용자가 등록한 To-do를 집중 세션에 연결할 수 없습니다."
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-06T10:00:00Z"
                            }
                          }
                          """)
                })),
    @ApiResponse(
        responseCode = "404",
        description = "요청한 To-do가 존재하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "TODO_NOT_FOUND",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "TODO_NOT_FOUND",
                                "message": "요청한 To-do가 존재하지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "409",
        description = "이미 활성 집중 세션이 존재함",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_ALREADY_ACTIVE",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_ALREADY_ACTIVE",
                                "message": "이미 진행 중인 집중 세션이 있어 새로운 집중 세션을 시작할 수 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "500",
        description = "서버 내부 오류",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INTERNAL_SERVER_ERROR",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INTERNAL_SERVER_ERROR",
                                "message": "서버 처리 중 오류가 발생했습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """)))
  })
  CommonResponse<FocusSessionStartResponse> startFocusSession(
      @Parameter(hidden = true) String userId,
      @Valid FocusSessionStartRequest requestBody,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 집중 세션에 To-do를 연결한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param requestBody 연결할 To-do ID
   * @param request HTTP 요청
   * @return 연결 후 집중 세션 정보
   */
  @Operation(
      summary = "집중 세션 To-do 연결",
      description =
          """
          Access Token으로 인증된 사용자의 집중 세션에 본인 소유의 To-do를 연결합니다.

          ### 요청 조건
          - `PATCH /api/v1/focus-sessions/{sessionId}/todo`로 요청하며 `Authorization: Bearer {accessToken}` 헤더와 `Content-Type: application/json`이 필요하고 Query 입력값은 없습니다.
          - 사용자 ID는 인증된 Access Token에서 확인합니다.
          - `sessionId` (Path, 필수): 대상 집중 세션의 문자열 ID입니다.
          - `todoId` (Body, 필수): 연결할 To-do ID로 `1` 이상의 정수여야 하며 요청 본문이 없거나 `todoId`가 누락·`null`·양수가 아니면 `400 INVALID_REQUEST`를 반환합니다.

          ### 처리 기준
          - 대상 집중 세션이 없으면 `404 FOCUS_SESSION_NOT_FOUND`를 반환하며 인증된 사용자 소유가 아닌 세션에는 접근할 수 없습니다.
          - 연결할 To-do가 삭제되지 않은 상태로 존재하고 인증된 사용자 소유인지 확인합니다.
          - 집중 세션이 `COMPLETED` 또는 `STOPPED` 상태이면 연결할 수 없으며 상태 전이와 연결 변경이 경합해도 종료된 세션의 연결은 변경되지 않습니다.
          - 세션의 상태와 설정 시간은 유지하고 To-do 연결 및 수정 시각만 갱신합니다.

          ### 응답 및 프론트 연동
          - HTTP 200 응답으로 `success`, `data`, `meta`를 반환하며 `data`에는 `sessionId`, `status`, `focusMinutes`, `breakMinutes`, `repeatCount`, `startedAt`이 포함됩니다.
          - 시작 시각은 DB에 UTC로 저장되며 응답은 ISO 8601 `date-time` 형식입니다.

          ### 오류 코드
          - `400 INVALID_REQUEST`: 요청 본문 누락 또는 `todoId` 누락·`null`·양수가 아닌 값
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 FOCUS_SESSION_TODO_LINK_FORBIDDEN`: 본인의 집중 세션이 아니거나 다른 사용자의 To-do를 연결하려는 경우
          - `404 FOCUS_SESSION_NOT_FOUND`: 요청한 집중 세션이 존재하지 않는 경우
          - `404 TODO_NOT_FOUND`: 요청한 To-do가 존재하지 않거나 삭제된 경우
          - `409 FOCUS_SESSION_TODO_LINK_CONFLICT`: 집중 세션이 이미 종료된 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
      requestBody =
          @RequestBody(
              description = "집중 세션에 연결할 To-do ID",
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = FocusSessionTodoLinkRequest.class),
                      examples =
                          @ExampleObject(
                              name = "집중 세션 To-do 연결 요청",
                              value =
                                  """
                                  {
                                    "todoId": 1
                                  }
                                  """))))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "집중 세션에 To-do 연결 성공",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples =
                    @ExampleObject(
                        name = "집중 세션 To-do 연결 성공",
                        value =
                            """
                            {
                              "success": true,
                              "data": {
                                "sessionId": "session_01J9ABCDEF",
                                "status": "FOCUSING",
                                "focusMinutes": 25,
                                "breakMinutes": 5,
                                "repeatCount": 4,
                                "startedAt": "2026-10-06T01:00:00Z"
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T01:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "400",
        description = "요청 필드 검증 실패",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_REQUEST",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_REQUEST",
                                "message": "요청 필드 또는 도메인 검증 조건이 올바르지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T01:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "401",
        description = "Access Token이 없거나 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_ACCESS_TOKEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_ACCESS_TOKEN",
                                "message": "accessToken이 없거나 형식이 올바르지 않거나 만료·폐기되었습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T01:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "403",
        description = "집중 세션 또는 연결할 To-do에 접근 권한이 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_TODO_LINK_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_TODO_LINK_FORBIDDEN",
                                "message": "본인의 집중 세션이 아니거나 다른 사용자의 To-do를 연결할 권한이 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T01:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "404",
        description = "집중 세션 또는 To-do가 존재하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples = {
                  @ExampleObject(
                      name = "FOCUS_SESSION_NOT_FOUND",
                      summary = "집중 세션을 찾을 수 없음",
                      value =
                          """
                          {
                            "success": false,
                            "error": {
                              "code": "FOCUS_SESSION_NOT_FOUND",
                              "message": "요청한 집중 세션이 존재하지 않습니다."
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-06T01:00:00Z"
                            }
                          }
                          """),
                  @ExampleObject(
                      name = "TODO_NOT_FOUND",
                      summary = "To-do를 찾을 수 없음",
                      value =
                          """
                          {
                            "success": false,
                            "error": {
                              "code": "TODO_NOT_FOUND",
                              "message": "요청한 To-do가 존재하지 않습니다."
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-06T01:00:00Z"
                            }
                          }
                          """)
                })),
    @ApiResponse(
        responseCode = "409",
        description = "종료된 집중 세션에는 To-do를 연결할 수 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_TODO_LINK_CONFLICT",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_TODO_LINK_CONFLICT",
                                "message": "종료된 집중 세션에는 To-do를 연결할 수 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T01:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "500",
        description = "서버 내부 오류",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INTERNAL_SERVER_ERROR",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INTERNAL_SERVER_ERROR",
                                "message": "서버 처리 중 오류가 발생했습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T01:00:00Z"
                              }
                            }
                            """)))
  })
  CommonResponse<FocusSessionTodoLinkResponse> linkFocusSessionTodo(
      @Parameter(hidden = true) String userId,
      @Parameter(description = "집중 세션 ID", example = "session_01J9ABCDEF", required = true)
          String sessionId,
      @Valid FocusSessionTodoLinkRequest requestBody,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 집중 세션 상태를 요청된 동작으로 변경한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param requestBody 변경 동작
   * @param request HTTP 요청
   * @return 변경된 상태와 서버 기준 타이머 정보
   */
  @Operation(
      summary = "집중 세션 상태 변경",
      description =
          """
          Access Token으로 인증된 사용자의 집중 세션 상태를 `action`에 따라 변경합니다.

          ### 요청 조건
          - `PATCH /api/v1/focus-sessions/{sessionId}/status`로 요청하며 `Authorization: Bearer {accessToken}` 헤더와 `Content-Type: application/json`이 필요하고 Query Parameter는 없습니다.
          - 사용자 ID는 인증된 Access Token에서 확인합니다.
          - `sessionId` (Path, 필수): 상태를 변경할 집중 세션의 문자열 ID입니다.
          - `action` (Body, 필수): `PAUSE`, `RESUME`, `STOP`, `COMPLETE` 중 하나여야 합니다.

          ### 처리 기준
          - `PAUSE`는 `FOCUSING`에서만, `RESUME`은 `PAUSED`에서만 허용합니다.
          - `STOP`은 `FOCUSING`, `PAUSED`, `RESTING`에서 허용해 사용자가 정상 완료 전에 세션을 종료하고, `COMPLETE`는 `AWAITING_EXTENSION`에서만 허용해 세션을 정상 완료합니다.
          - 허용되지 않은 상태 전이 또는 이미 종료된 세션에 대한 요청은 `409 INVALID_FOCUS_SESSION_STATE`를 반환합니다.
          - MySQL 원본 상태와 복구 기한을 사용자 행 → 세션 행 잠금 순서로 검증하며 경과한 집중·휴식 단계는 예정 경계 시각 기준으로 먼저 반영합니다.
          - 상태·회차·시간 구간 변경, 정상 요청의 `last_seen_at`, `event_version` 및 Transactional Outbox를 MySQL 트랜잭션으로 저장하며 종료 요청은 Redis 삭제 이벤트를 기록하고 실패한 요청은 접속 시각을 갱신하지 않습니다.
          - Redis 동기화는 Outbox 작업으로 비동기 재시도하며 MySQL 및 Outbox 커밋 성공 후에는 Redis 장애와 관계없이 요청을 성공 처리합니다.
          - 마지막 정상 접속 시각부터 300초 이상 경과한 세션은 해당 시각까지 정산·종료한 뒤 `409 INVALID_FOCUS_SESSION_STATE`를 반환합니다.

          ### 응답 및 프론트 연동
          - HTTP 200 응답의 `data`에는 `sessionId`, `previousStatus`, `status`, `action`, `changedAt`, `serverTime`, `currentCycle`, `totalCycles`, `remainingCycles`, `phaseRemainingSeconds`, `phaseEndsAt`을 반환합니다.
          - `currentCycle`은 1부터 시작하며 `remainingCycles`는 현재 회차를 포함한 미완료 회차 수로 `STOP`은 종료 직전 기준, `COMPLETE`는 0입니다.
          - `PAUSE`는 잔여 초를 고정하고 `phaseEndsAt`을 `null`로 반환하며, `RESUME`은 서버 시각 기준으로 종료 시각을 다시 계산하고, `STOP`과 `COMPLETE`는 `phaseRemainingSeconds` 및 `phaseEndsAt`을 `null`로 반환합니다.
          - 시각은 ISO 8601 형식으로 반환하고 서버 저장 기준은 UTC입니다.

          ### 오류 코드
          - `400 INVALID_REQUEST`: 요청 본문이 없거나 `action` 누락·`null`·허용되지 않은 값
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 FOCUS_SESSION_STATUS_UPDATE_FORBIDDEN`: 본인 소유가 아닌 집중 세션의 상태 변경을 요청한 경우
          - `404 FOCUS_SESSION_NOT_FOUND`: 요청한 집중 세션이 존재하지 않는 경우
          - `409 INVALID_FOCUS_SESSION_STATE`: 현재 상태에서 요청한 동작을 수행할 수 없거나 복구 기한이 만료된 경우
          - `500 INTERNAL_SERVER_ERROR`: MySQL 또는 Outbox 저장 실패 등 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
      requestBody =
          @RequestBody(
              description = "집중 세션 상태 변경 동작",
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = FocusSessionStatusUpdateRequest.class),
                      examples =
                          @ExampleObject(
                              name = "집중 일시정지",
                              value =
                                  """
                              { "action": "PAUSE" }
                              """))))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "집중 세션 상태 변경 성공",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples =
                    @ExampleObject(
                        name = "집중 세션 일시정지 성공",
                        value =
                            """
                            {
                              "success": true,
                              "data": {
                                "sessionId": "session_01J9ABCDEF",
                                "previousStatus": "FOCUSING",
                                "status": "PAUSED",
                                "action": "PAUSE",
                                "changedAt": "2026-10-13T06:10:00Z",
                                "serverTime": "2026-10-13T06:10:00Z",
                                "currentCycle": 2,
                                "totalCycles": 3,
                                "remainingCycles": 2,
                                "phaseRemainingSeconds": 900,
                                "phaseEndsAt": null
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T06:10:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "400",
        description = "요청 본문 또는 action이 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_REQUEST",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_REQUEST",
                                "message": "요청 필드 또는 도메인 검증 조건이 올바르지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T06:10:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "401",
        description = "Access Token이 없거나 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_ACCESS_TOKEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_ACCESS_TOKEN",
                                "message": "accessToken이 없거나 형식이 올바르지 않거나 만료·폐기되었습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T06:10:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "403",
        description = "다른 사용자의 세션이거나 상태 변경 권한이 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_STATUS_UPDATE_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_STATUS_UPDATE_FORBIDDEN",
                                "message": "다른 사용자의 집중 세션 상태를 변경할 수 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T06:10:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "404",
        description = "집중 세션을 찾을 수 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_NOT_FOUND",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_NOT_FOUND",
                                "message": "요청한 집중 세션이 존재하지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T06:10:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "409",
        description = "현재 상태에서 동작할 수 없거나 복구 기한이 만료됨",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_FOCUS_SESSION_STATE",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_FOCUS_SESSION_STATE",
                                "message": "현재 집중 세션 상태에서 요청한 동작을 수행할 수 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T06:10:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "500",
        description = "MySQL 또는 Outbox 저장 실패",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INTERNAL_SERVER_ERROR",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INTERNAL_SERVER_ERROR",
                                "message": "서버 처리 중 오류가 발생했습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-13T06:10:00Z"
                              }
                            }
                            """)))
  })
  CommonResponse<FocusSessionStatusUpdateResponse> updateFocusSessionStatus(
      @Parameter(hidden = true) String userId,
      @Parameter(description = "집중 세션 ID", example = "session_01J9ABCDEF", required = true)
          String sessionId,
      @Valid FocusSessionStatusUpdateRequest requestBody,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 마지막 기본 회차의 집중시간을 연장한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param requestBody 연장 시간
   * @param request HTTP 요청
   * @return 성공 여부와 요청 메타데이터
   */
  @Operation(
      summary = "집중 세션 시간 연장",
      description =
          """
          `AWAITING_EXTENSION` 상태인 마지막 기본 회차의 집중시간을 연장하고 `FOCUSING`으로 전환합니다.

          ### 요청 조건
          - `POST /api/v1/focus-sessions/{sessionId}/extension`으로 요청하며 `Authorization: Bearer {accessToken}` 헤더와 `Content-Type: application/json`이 필요하고 Query Parameter는 없습니다.
          - `sessionId` (Path, 필수): 집중시간을 연장할 집중 세션의 문자열 ID입니다.
          - `extensionMinute` (Body, 필수): `1` 이상의 양의 정수(분)여야 합니다.

          ### 처리 기준
          - 기존 마지막 회차의 계획 집중시간에 연장 시간을 더하고 새로운 `FOCUS` 시간 구간을 시작합니다.
          - 기본 집중 완료 시각은 유지하며 연장 집중 종료 후에는 휴식 없이 다시 `AWAITING_EXTENSION` 상태가 됩니다.
          - 상태·복구 기한 검증은 사용자 행 → 세션 행 잠금 순서로 처리하며 마지막 접속으로부터 300초 이상 경과한 세션은 연장할 수 없습니다.
          - 상태와 회차 변경, 접속 시각, 이벤트 버전 및 Transactional Outbox를 같은 트랜잭션에 저장하며 Redis 동기화는 Outbox로 재시도합니다.

          ### 응답 및 프론트 연동
          - HTTP 200 응답으로 `data` 없이 `success`와 `meta`(`requestId`, `timestamp`)만 반환합니다.
          - 연장 후 최신 타이머 상태가 필요하면 `GET /api/v1/focus-sessions/active`로 조회합니다.

          ### 오류 코드
          - `400 INVALID_REQUEST`: 요청 본문 또는 연장 시간이 유효하지 않은 경우
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 유효하지 않은 경우
          - `403 FOCUS_SESSION_EXTEND_FORBIDDEN`: 세션을 연장할 권한이 없는 경우
          - `404 FOCUS_SESSION_NOT_FOUND`: 세션이 존재하지 않는 경우
          - `409 FOCUS_SESSION_EXTENSION_CONFLICT`: 연장 대기 상태가 아니거나 복구 기한이 만료된 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
      requestBody =
          @RequestBody(
              description = "집중 세션 연장 시간",
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = FocusSessionExtensionRequest.class),
                      examples =
                          @ExampleObject(
                              name = "집중 세션 5분 연장",
                              value =
                                  """
                                  { "extensionMinute": 5 }
                                  """))))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "집중 세션 시간 연장 성공",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples =
                    @ExampleObject(
                        name = "집중 세션 시간 연장 성공",
                        value =
                            """
                            {
                              "success": true,
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "400",
        description = "요청 또는 연장 시간이 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_REQUEST",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_REQUEST",
                                "message": "요청 필드 또는 도메인 검증 조건이 올바르지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "401",
        description = "Access Token이 없거나 유효하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_ACCESS_TOKEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_ACCESS_TOKEN",
                                "message": "accessToken이 없거나 형식이 올바르지 않거나 만료·폐기되었습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "403",
        description = "세션을 연장할 권한이 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_EXTEND_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_EXTEND_FORBIDDEN",
                                "message": "집중 세션을 연장할 권한이 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "404",
        description = "집중 세션이 존재하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_NOT_FOUND",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_NOT_FOUND",
                                "message": "요청한 집중 세션이 존재하지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "409",
        description = "현재 상태에서 연장할 수 없거나 복구 기한이 만료됨",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_SESSION_EXTENSION_CONFLICT",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_SESSION_EXTENSION_CONFLICT",
                                "message": "현재 집중 세션 상태에서 시간을 연장할 수 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "500",
        description = "서버 내부 처리 오류",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INTERNAL_SERVER_ERROR",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INTERNAL_SERVER_ERROR",
                                "message": "서버 처리 중 오류가 발생했습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """)))
  })
  CommonResponse<Void> extendFocusSession(
      @Parameter(hidden = true) String userId,
      @Parameter(description = "집중 세션 ID", example = "session_01J9ABCDEF", required = true)
          String sessionId,
      @Valid FocusSessionExtensionRequest requestBody,
      @Parameter(hidden = true) HttpServletRequest request);
}
