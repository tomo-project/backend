package com.tomo.retrospective.controller.docs;

import com.tomo.common.openapi.OpenApiConfig;
import com.tomo.common.response.CommonResponse;
import com.tomo.common.response.ErrorResponse;
import com.tomo.retrospective.dto.request.FocusReflectionCreateRequest;
import com.tomo.retrospective.dto.request.FocusReflectionUpdateRequest;
import com.tomo.retrospective.dto.response.FocusReflectionCreateResponse;
import com.tomo.retrospective.dto.response.FocusReflectionDetailResponse;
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

/** 집중 회고 API 명세. */
@Tag(name = "Focus Record", description = "집중 회고 관리")
public interface RetrospectiveApiDocs {
  /**
   * 종료된 집중 세션에 집중 회고를 작성한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param requestBody 집중 회고 작성 요청 본문
   * @param request HTTP 요청
   * @return 생성된 기록 ID와 요청 메타데이터
   */
  @Operation(
      summary = "집중 회고 작성",
      description =
          """
          Access Token으로 인증된 사용자의 종료된 집중 세션에 집중 회고를 작성합니다.

          ### 요청 방법
          - `POST /api/v1/focus-records/{sessionId}/reflection`
          - `Authorization: Bearer {accessToken}` 헤더가 필요합니다.
          - `Content-Type: application/json`
          - 사용자 ID는 인증된 Access Token에서 확인합니다.
          - Query Parameter는 없습니다.

          ### Path Parameter
          - `sessionId`: 회고를 작성할 집중 세션의 문자열 ID입니다.

          ### 요청 필드
          - `focusScore`: 필수이며 1~5 사이의 집중도 점수 정수입니다.
          - `distractions`: 선택이며 방해요소 코드 목록(`SMARTPHONE_SNS`, `NOISE`, `FATIGUE`, `DISTRACTING_THOUGHTS`, `OTHERS_INTERRUPTION`, `OTHER`)입니다. 중복 값과 `null`은 허용하지 않습니다.
          - `otherDistraction`: 선택이며 기타 방해요소 문자열(최대 500자)입니다. 공백만 전달하면 `null`로 저장합니다.
          - `note`: 선택이며 한 줄 회고 문자열(최대 500자)입니다. 공백만 전달하면 `null`로 저장합니다.

          ### 처리 기준
          - 요청자의 인증 정보와 대상 집중 세션의 존재·소유권·종료 상태(`COMPLETED`, `STOPPED`)를 검증합니다.
          - 하나의 집중 세션에는 회고를 한 번만 작성할 수 있으며, 중복 작성이나 동시 요청 충돌은 `409 FOCUS_RECORD_ALREADY_EXISTS`로 차단합니다.
          - 날짜·시간은 ISO 8601 형식을 사용하며 서버 저장 기준은 UTC입니다.

          ### 성공 응답
          - HTTP 200 응답은 공통 `success`, `data`, `meta` 형식입니다.
          - `data`에는 생성된 집중 회고의 `recordId`를 반환합니다.

          ### 오류 응답
          - `400 INVALID_REQUEST`: 요청 본문이 없거나 요청 필드·도메인 검증 조건이 올바르지 않은 경우
          - `401 INVALID_ACCESS_TOKEN`: accessToken이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 FOCUS_RECORD_CREATE_FORBIDDEN`: 다른 사용자의 집중 세션에 회고를 작성할 권한이 없는 경우
          - `404 FOCUS_SESSION_NOT_FOUND`: 요청한 집중 세션이 존재하지 않는 경우
          - `409 FOCUS_RECORD_ALREADY_EXISTS`: 해당 집중 세션에 이미 작성된 회고가 존재하는 경우
          - `409 FOCUS_SESSION_NOT_COMPLETED`: 집중 세션이 종료되지 않아 회고를 작성할 수 없는 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 처리 중 오류가 발생한 경우
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
      requestBody =
          @RequestBody(
              required = true,
              description = "집중 회고 작성 요청 본문",
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = FocusReflectionCreateRequest.class),
                      examples =
                          @ExampleObject(
                              name = "집중 회고 작성 요청",
                              value =
                                  """
                                  {
                                    "focusScore": 4,
                                    "distractions": [
                                      "SMARTPHONE_SNS",
                                      "FATIGUE"
                                    ],
                                    "otherDistraction": "택배 도착",
                                    "note": "계획한 내용을 대부분 완료했다."
                                  }
                                  """))))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "집중 회고 작성 성공",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples =
                    @ExampleObject(
                        name = "집중 회고 작성 성공",
                        value =
                            """
                            {
                              "success": true,
                              "data": {
                                "recordId": 1
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "400",
        description = "잘못된 요청",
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "401",
        description = "인증 실패",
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "403",
        description = "작성 권한 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_RECORD_CREATE_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_RECORD_CREATE_FORBIDDEN",
                                "message": "다른 사용자의 집중 세션에 회고를 작성할 권한이 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "404",
        description = "집중 세션 없음",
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "409",
        description = "중복 작성 또는 미종료 세션",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples = {
                  @ExampleObject(
                      name = "FOCUS_RECORD_ALREADY_EXISTS",
                      value =
                          """
                          {
                            "success": false,
                            "error": {
                              "code": "FOCUS_RECORD_ALREADY_EXISTS",
                              "message": "해당 집중 세션에 이미 작성된 회고가 존재합니다."
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-06T10:00:00+09:00"
                            }
                          }
                          """),
                  @ExampleObject(
                      name = "FOCUS_SESSION_NOT_COMPLETED",
                      value =
                          """
                          {
                            "success": false,
                            "error": {
                              "code": "FOCUS_SESSION_NOT_COMPLETED",
                              "message": "집중 세션이 종료되지 않아 회고를 작성할 수 없습니다."
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-06T10:00:00+09:00"
                            }
                          }
                          """)
                })),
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """)))
  })
  CommonResponse<FocusReflectionCreateResponse> createFocusReflection(
      @Parameter(hidden = true) String userId,
      @Parameter(description = "집중 세션 ID", example = "session_01J9ABCDEF", required = true)
          String sessionId,
      @Valid FocusReflectionCreateRequest requestBody,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 인증된 사용자가 작성한 집중 회고를 수정한다.
   *
   * @param userId 인증된 사용자 ID
   * @param recordId 수정할 집중 기록 ID
   * @param requestBody 집중 회고 수정 요청 본문
   * @param request HTTP 요청
   * @return 데이터가 없는 성공 응답
   */
  @Operation(
      summary = "집중 회고 수정",
      description =
          """
          Access Token으로 인증된 사용자가 작성한 집중 회고를 부분 수정합니다.

          ### 요청 방법
          - `PATCH /api/v1/focus-records/{recordId}/reflection`
          - `Authorization: Bearer {accessToken}` 헤더가 필요합니다.
          - `Content-Type: application/json`
          - 사용자 ID는 인증된 Access Token에서 확인합니다.
          - Query Parameter는 없습니다.

          ### Path Parameter
          - `recordId`: 수정할 집중 기록 ID(1 이상의 정수)입니다.

          ### 요청 필드
          - 모든 필드는 선택이며, 최소 1개 이상의 필드를 전달해야 합니다. 요청에서 생략한 필드는 기존 값을 유지합니다.
          - `focusScore`: 선택이며 1~5 사이의 집중도 점수 정수입니다. 명시적으로 `null`은 전달할 수 없습니다.
          - `distractions`: 선택이며 방해요소 코드 목록(`SMARTPHONE_SNS`, `NOISE`, `FATIGUE`, `DISTRACTING_THOUGHTS`, `OTHERS_INTERRUPTION`, `OTHER`)입니다. 중복 값과 원소 `null`은 허용하지 않으며, `null` 또는 빈 배열(`[]`)을 명시하면 기존 방해요소를 모두 초기화합니다.
          - `otherDistraction`: 선택이며 기타 방해요소 문자열(최대 500자)입니다. `null` 또는 공백만 전달하면 `null`로 초기화합니다.
          - `note`: 선택이며 한 줄 회고 문자열(최대 500자)입니다. `null` 또는 공백만 전달하면 `null`로 초기화합니다.

          ### 처리 기준
          - 서버는 요청자의 인증 정보와 대상 집중 회고의 존재·소유권을 검증합니다.
          - 동일한 집중 회고에 대한 동시 수정 요청으로 충돌이 발생하면 `409 FOCUS_RECORD_UPDATE_CONFLICT`로 차단합니다.
          - 날짜·시간은 ISO 8601 형식을 사용하며 서버 저장 기준은 UTC입니다.

          ### 성공 응답
          - HTTP 200 응답은 `data` 없이 공통 `success`, `meta` 형식입니다.

          ### 오류 응답
          - `400 INVALID_REQUEST`: 요청 본문이 없거나 요청 필드·도메인 검증 조건이 올바르지 않은 경우
          - `401 INVALID_ACCESS_TOKEN`: accessToken이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 FOCUS_RECORD_UPDATE_FORBIDDEN`: 다른 사용자가 작성한 집중 회고를 수정할 권한이 없는 경우
          - `404 FOCUS_RECORD_NOT_FOUND`: 요청한 집중 회고가 존재하지 않는 경우
          - `409 FOCUS_RECORD_UPDATE_CONFLICT`: 동일한 집중 회고에 대한 동시 수정 요청으로 충돌이 발생했습니다.
          - `500 INTERNAL_SERVER_ERROR`: 서버 처리 중 오류가 발생한 경우
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
      requestBody =
          @RequestBody(
              required = true,
              description = "집중 회고 수정 요청 본문",
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = FocusReflectionUpdateRequest.class),
                      examples =
                          @ExampleObject(
                              name = "집중 회고 수정 요청",
                              value =
                                  """
                                  {
                                    "focusScore": 4,
                                    "distractions": [
                                      "SMARTPHONE_SNS",
                                      "FATIGUE"
                                    ],
                                    "otherDistraction": "택배 도착",
                                    "note": "계획한 내용을 대부분 완료했다."
                                  }
                                  """))))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "집중 회고 수정 성공",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples =
                    @ExampleObject(
                        name = "집중 회고 수정 성공",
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
        description = "잘못된 요청",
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "401",
        description = "인증 실패",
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "403",
        description = "수정 권한 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_RECORD_UPDATE_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_RECORD_UPDATE_FORBIDDEN",
                                "message": "다른 사용자가 작성한 집중 회고를 수정할 권한이 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "404",
        description = "집중 회고 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_RECORD_NOT_FOUND",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_RECORD_NOT_FOUND",
                                "message": "요청한 집중 회고가 존재하지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "409",
        description = "동시 수정 충돌",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_RECORD_UPDATE_CONFLICT",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_RECORD_UPDATE_CONFLICT",
                                "message": "동일한 집중 회고에 대한 동시 수정 요청으로 충돌이 발생했습니다."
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """)))
  })
  CommonResponse<Void> updateFocusReflection(
      @Parameter(hidden = true) String userId,
      @Parameter(description = "집중 기록 ID", example = "1", required = true) Long recordId,
      @Valid FocusReflectionUpdateRequest requestBody,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 인증된 사용자가 작성한 집중 회고 상세 정보를 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param recordId 조회할 집중 기록 ID
   * @param request HTTP 요청
   * @return 집중 회고 상세 조회 응답
   */
  @Operation(
      summary = "집중 회고 상세 조회",
      description =
          """
          Access Token으로 인증된 사용자가 작성한 집중 회고의 상세 정보를 조회합니다.

          ### 요청 방법
          - `GET /api/v1/focus-records/{recordId}`
          - `Authorization: Bearer {accessToken}` 헤더가 필요합니다.
          - 사용자 ID는 인증된 Access Token에서 확인합니다.
          - Query Parameter와 Request Body는 없습니다.

          ### Path Parameter
          - `recordId`: 조회할 집중 기록 ID(1 이상의 정수)입니다.

          ### 처리 기준
          - 서버는 요청자의 인증 정보와 대상 집중 회고의 존재·소유권을 검증합니다.
          - 날짜·시간은 ISO 8601 형식을 사용하며 서버 저장 기준은 UTC입니다.

          ### 성공 응답
          - HTTP 200 응답은 공통 `success`, `data`, `meta` 형식입니다.
          - `data`에는 `sessionId`, `focusScore`, `distractions`, `otherDistraction`, `note`를 반환합니다.
          - 선택한 방해요소가 없으면 `distractions`는 빈 배열(`[]`)을 반환합니다.

          ### 오류 응답
          - `400 INVALID_RECORD_ID`: recordId가 올바르지 않거나 유효한 ID 형식이 아닌 경우
          - `401 INVALID_ACCESS_TOKEN`: accessToken이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 FOCUS_RECORD_VIEW_FORBIDDEN`: 다른 사용자가 작성한 집중 회고를 조회할 권한이 없는 경우
          - `404 FOCUS_RECORD_NOT_FOUND`: 요청한 집중 회고가 존재하지 않는 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 처리 중 오류가 발생한 경우
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "집중 회고 상세 조회 성공",
        useReturnTypeSchema = true,
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                examples =
                    @ExampleObject(
                        name = "집중 회고 상세 조회 성공",
                        value =
                            """
                            {
                              "success": true,
                              "data": {
                                "sessionId": "session_01J9ABCDEF",
                                "focusScore": 4,
                                "distractions": [
                                  "SMARTPHONE_SNS",
                                  "FATIGUE"
                                ],
                                "otherDistraction": "택배 도착",
                                "note": "계획한 내용을 대부분 완료했다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "400",
        description = "유효하지 않은 기록 ID",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_RECORD_ID",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_RECORD_ID",
                                "message": "recordId가 올바르지 않거나 유효한 ID 형식이 아닙니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "401",
        description = "인증 실패",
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "403",
        description = "조회 권한 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_RECORD_VIEW_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_RECORD_VIEW_FORBIDDEN",
                                "message": "다른 사용자가 작성한 집중 회고를 조회할 권한이 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "404",
        description = "집중 회고 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "FOCUS_RECORD_NOT_FOUND",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "FOCUS_RECORD_NOT_FOUND",
                                "message": "요청한 집중 회고가 존재하지 않습니다."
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
                                "timestamp": "2026-10-06T10:00:00+09:00"
                              }
                            }
                            """)))
  })
  CommonResponse<FocusReflectionDetailResponse> getFocusReflectionDetail(
      @Parameter(hidden = true) String userId,
      @Parameter(description = "집중 기록 ID", example = "1", required = true) Long recordId,
      @Parameter(hidden = true) HttpServletRequest request);
}
