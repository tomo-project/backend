package com.tomo.todo.controller.docs;

import com.tomo.common.openapi.OpenApiConfig;
import com.tomo.common.response.CommonResponse;
import com.tomo.common.response.ErrorResponse;
import com.tomo.todo.dto.request.TodoCreateRequest;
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
import org.springframework.http.MediaType;

/** To-do 기능 명세. */
@Tag(name = "Todo", description = "To-do 관리 기능")
public interface TodoApiDocs {

  /**
   * 인증된 사용자의 To-do를 생성한다.
   *
   * @param userId 인증된 사용자 ID
   * @param requestBody To-do 생성 요청 본문
   * @param request HTTP 요청
   * @return 데이터가 없는 성공 응답
   */
  @Operation(
      summary = "To-do 생성",
      description =
          """
          Access Token으로 인증된 사용자가 필수 정보와 선택 알림 시각을 입력해 To-do를 생성합니다.

          ### 요청 방법
          - `POST /api/v1/todos`
          - `Authorization: Bearer {accessToken}` 헤더가 필요합니다.
          - `Content-Type: application/json`
          - 사용자 ID는 인증된 Access Token에서 확인합니다.
          - Path, Query 입력값은 없습니다.

          ### 요청 필드 및 검증 규칙
          - `title`: To-do 제목으로 필수값이며 빈 문자열·공백만 있는 문자열·앞뒤 공백(줄 바꿈 없는 공백 포함)을 허용하지 않고 유니코드 코드 포인트 기준 1~200자여야 합니다.
          - `category`: 공부 카테고리 이름으로 필수값이며 앞뒤 공백 없이 1~100자여야 하고, 현재 인증된 사용자에게 실제로 등록된 카테고리여야 합니다.
          - `priority`: 우선순위로 필수값이며 `HIGH`, `MEDIUM`, `LOW` 중 하나여야 합니다.
          - `dueDate`: 마감일로 필수값이며 ISO 8601 날짜 형식(`YYYY-MM-DD`)을 사용합니다.
          - `estimatedMinutes`: 예상 학습시간(분)으로 필수값이며 `1` 이상의 양의 정수여야 합니다.
          - `reminderAt`: 알림 시각으로 선택 항목(`null` 또는 생략 가능)이며, 전달 시 ISO 8601 `date-time` 형식(예: `2026-10-06T18:00:00+09:00`)을 사용하고 서버에는 UTC 기준으로 변환되어 저장됩니다.
          - 요청 본문이 없거나 필수값 누락·형식 오류·미등록 카테고리 등 도메인 검증 조건을 충족하지 못하면 `400 INVALID_REQUEST`를 반환합니다.

          ### 생성 및 저장 기준
          - 신규 To-do는 인증된 사용자의 식별값(`users_id`)과 함께 미완료(`completed_at = null`)·미삭제(`deleted_at = null`) 상태로 저장됩니다.
          - 생성 시각(`created_at`)과 수정 시각(`updated_at`)은 서버 UTC 시각 기준으로 기록됩니다.

          ### 성공 응답 및 프론트 연동
          - HTTP 200 응답으로 `data` 필드 없이 `success: true`와 `meta`(`requestId`, `timestamp`)만 반환합니다.
          - 알림을 설정하지 않는 경우 `reminderAt` 필드를 생략하거나 `null`로 전달할 수 있습니다.

          ### 오류 응답
          - `400 INVALID_REQUEST`: 요청 본문 누락, 필수 필드 누락, 문자열 공백·길이 제한 위반, 예상 학습시간 1분 미만, 등록되지 않은 카테고리 지정 또는 형식 오류
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 TODO_CREATE_FORBIDDEN`: To-do를 생성할 권한이 없는 경우
          - `409 CONCURRENT_REQUEST_CONFLICT`: 동일한 To-do 생성 요청이 동시에 처리되어 충돌이 발생한 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
      requestBody =
          @RequestBody(
              description = "To-do 생성 요청 본문",
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = TodoCreateRequest.class),
                      examples =
                          @ExampleObject(
                              name = "To-do 생성 요청",
                              value =
                                  """
                                  {
                                    "title": "자료구조 2장 학습",
                                    "category": "전공",
                                    "priority": "HIGH",
                                    "dueDate": "2026-10-06",
                                    "estimatedMinutes": 60,
                                    "reminderAt": "2026-10-06T18:00:00+09:00"
                                  }
                                  """))))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "To-do 생성 성공 (data 필드 없이 success와 meta만 반환)",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples =
                    @ExampleObject(
                        value =
                            """
                            {
                              "success": true,
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "400",
        description = "요청 필드 또는 도메인 검증 조건 실패",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "401",
        description = "Access Token 인증 실패",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "403",
        description = "To-do 생성 권한 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "TODO_CREATE_FORBIDDEN",
                                "message": "To-do를 생성할 권한이 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "409",
        description = "동일한 To-do 생성 동시 요청 충돌",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "CONCURRENT_REQUEST_CONFLICT",
                                "message": "동일한 To-do 생성 요청이 동시에 처리되어 충돌이 발생했습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00+09:00"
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """)))
  })
  CommonResponse<Void> createTodo(
      @Parameter(hidden = true) String userId,
      @Valid TodoCreateRequest requestBody,
      @Parameter(hidden = true) HttpServletRequest request);
}
