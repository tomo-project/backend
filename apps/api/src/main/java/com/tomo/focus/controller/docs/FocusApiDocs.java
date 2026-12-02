package com.tomo.focus.controller.docs;

import com.tomo.common.openapi.OpenApiConfig;
import com.tomo.common.response.CommonResponse;
import com.tomo.common.response.ErrorResponse;
import com.tomo.focus.dto.request.FocusSessionStartRequest;
import com.tomo.focus.dto.request.FocusSessionTodoLinkRequest;
import com.tomo.focus.dto.response.FocusSessionStartResponse;
import com.tomo.focus.dto.response.FocusSessionTodoLinkResponse;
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

/** 집중 세션 API 명세. */
@Tag(name = "Focus Session", description = "집중 세션 관리")
public interface FocusApiDocs {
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

          ### 요청 방법
          - `POST /api/v1/focus-sessions`
          - `Authorization: Bearer {accessToken}` 헤더가 필요합니다.
          - `Content-Type: application/json`
          - 사용자 ID는 인증된 Access Token에서 확인합니다.
          - Path, Query 입력값은 없습니다.

          ### 요청 필드 및 검증 규칙
          - `focusMinutes`: 집중시간(분)으로 필수값이며 `1` 이상의 정수여야 합니다. 초 단위 저장을 위해 `35,791,394` 이하로 제한합니다.
          - `breakMinutes`: 휴식시간(분)으로 필수값이며 `0` 이상의 정수여야 합니다. 초 단위 저장을 위해 `35,791,394` 이하로 제한합니다.
          - `repeatCount`: 반복 횟수로 필수값이며 `1` 이상의 정수여야 합니다.
          - `todoId`: 연결할 To-do ID로 선택값이며, 전달 시 `1` 이상의 정수여야 합니다. 생략하거나 `null`이면 To-do를 연결하지 않습니다.
          - 요청 본문이 없거나 필수값 누락·형식 오류·범위 위반이 있으면 `400 INVALID_REQUEST`를 반환합니다.

          ### 생성 및 저장 기준
          - 집중시간과 휴식시간은 분 단위 요청값을 초 단위로 변환해 저장합니다.
          - `todoId`가 전달되면 해당 To-do가 존재하고 인증된 사용자 소유인지 확인합니다. 삭제된 To-do는 연결할 수 없습니다.
          - 사용자는 동시에 하나의 활성 집중 세션만 가질 수 있습니다. 세션 생성 처리는 사용자별로 직렬화되며, 기존 활성 세션이 있으면 생성을 거부합니다.
          - 세션 ID는 `session_` 접두사와 UUID를 사용한 문자열이며, 세션의 기본 키로 저장됩니다.
          - 시작 시각은 서버 시각을 UTC 기준으로 저장합니다.

          ### 성공 응답 및 프론트 연동
          - HTTP 200 응답으로 `success`, `data.sessionId`, `meta.requestId`, `meta.timestamp`를 반환합니다.
          - `sessionId`를 이후 집중 세션 조회·상태 변경 요청에 사용합니다.

          ### 오류 응답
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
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
        description = "Access Token이 없거나 유효하지 않음",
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
        description = "집중 세션 생성 권한이 없거나 연결한 To-do에 접근할 수 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples = {
                  @ExampleObject(
                      name = "집중 세션 생성 권한 없음",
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
                              "timestamp": "2026-10-06T10:00:00+09:00"
                            }
                          }
                          """),
                  @ExampleObject(
                      name = "To-do 접근 권한 없음",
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
                              "timestamp": "2026-10-06T10:00:00+09:00"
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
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

          ### 요청 방법
          - `PATCH /api/v1/focus-sessions/{sessionId}/todo`
          - `Authorization: Bearer {accessToken}` 헤더가 필요합니다.
          - `Content-Type: application/json`
          - 사용자 ID는 인증된 Access Token에서 확인합니다.
          - Query 입력값은 없습니다.

          ### Path Parameter
          - `sessionId`: 대상 집중 세션의 문자열 ID입니다.

          ### 요청 필드 및 검증 규칙
          - `todoId`: 연결할 To-do ID로 필수값이며 `1` 이상의 정수여야 합니다.
          - 요청 본문이 없거나 `todoId`가 누락·null·양수가 아니면 `400 INVALID_REQUEST`를 반환합니다.

          ### 연결 및 상태 기준
          - 대상 집중 세션이 없으면 `404 FOCUS_SESSION_NOT_FOUND`를 반환합니다.
          - 집중 세션이 인증된 사용자 소유인지 확인합니다. 다른 사용자의 세션에는 접근할 수 없습니다.
          - To-do가 존재하고 인증된 사용자 소유인지 확인합니다. 삭제된 To-do는 연결할 수 없습니다.
          - 집중 세션이 `COMPLETED` 또는 `STOPPED` 상태이면 연결할 수 없습니다. 상태 전이와 연결 변경이 경합해도 종료된 세션의 연결은 변경되지 않습니다.
          - 세션의 상태와 설정 시간은 유지하고 To-do 연결 및 수정 시각만 갱신합니다.

          ### 성공 응답
          - HTTP 200 응답으로 `success`, `data`와 `meta`를 반환합니다.
          - `data`에는 `sessionId`, `status`, `focusMinutes`, `breakMinutes`, `repeatCount`, `startedAt`이 포함됩니다.
          - 시작 시각은 DB에 UTC로 저장되며 응답은 ISO 8601 date-time 형식입니다.

          ### 오류 응답
          - `400 INVALID_REQUEST`: 요청 본문 누락 또는 `todoId` 누락·null·양수가 아닌 값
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
                      name = "집중 세션을 찾을 수 없음",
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
                      name = "To-do를 찾을 수 없음",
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
}
