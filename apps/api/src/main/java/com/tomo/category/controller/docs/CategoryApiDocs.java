package com.tomo.category.controller.docs;

import com.tomo.category.dto.request.CategoryCreateRequest;
import com.tomo.category.dto.request.CategoryUpdateRequest;
import com.tomo.category.dto.response.CategoryListResponse;
import com.tomo.common.openapi.OpenApiConfig;
import com.tomo.common.response.CommonResponse;
import com.tomo.common.response.ErrorResponse;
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

/** 공부 카테고리 기능 명세. */
@Tag(name = "Category", description = "공부 카테고리 관리 API")
public interface CategoryApiDocs {

  /**
   * 인증된 사용자의 공부 카테고리를 생성한다.
   *
   * @param userId 인증된 사용자 ID
   * @param requestBody 카테고리 생성 요청 본문
   * @param request HTTP 요청
   * @return 데이터가 없는 성공 응답
   */
  @Operation(
      summary = "카테고리 생성",
      description =
          """
          Access Token으로 인증된 사용자가 To-do에서 사용할 공부 카테고리를 생성합니다.

          ### 요청 조건
          - `POST /api/v1/category` (`Content-Type: application/json`)
          - `Authorization: Bearer {accessToken}` 헤더가 필요하며 사용자 ID는 인증된 Access Token에서 확인합니다.
          - Path, Query 입력값은 없습니다.
          - `name`: 생성할 공부 카테고리 이름으로 필수값이며 빈 문자열·공백만 있는 문자열·앞뒤 공백(줄 바꿈 없는 공백 포함)을 허용하지 않고 유니코드 코드 포인트 기준 1~100자여야 합니다.
          - 요청 본문이 없거나 `name`이 유효성 검증 조건을 충족하지 않으면 `400 INVALID_CATEGORY_NAME`을 반환합니다.

          ### 처리 기준
          - 카테고리는 인증된 사용자 소유(`users_id`)로 생성되며 생성 시각(`created_at`)과 수정 시각(`updated_at`)은 서버 UTC 시각 기준으로 기록됩니다.
          - 동일 사용자 내에서 같은 이름(`name`)의 카테고리가 이미 존재하면 `409 CATEGORY_ALREADY_EXISTS`를 반환합니다.
          - 동일한 이름의 카테고리 생성 요청이 동시에 처리되어 유니크 제약 조건 충돌이 발생하면 `409 CONCURRENT_REQUEST_CONFLICT`로 차단합니다.

          ### 응답 및 프론트 연동
          - HTTP 200 응답으로 `data` 필드 없이 `success: true`와 `meta`(`requestId`, `timestamp`)만 반환합니다.
          - 생성 후 카테고리 식별자(`categoryId`)가 필요한 경우 카테고리 목록 조회(`GET /api/v1/category`)를 호출해 갱신할 수 있습니다.

          ### 오류 코드
          - `400 INVALID_CATEGORY_NAME`: 요청 본문 누락, `name` 누락·공백·앞뒤 공백 포함 또는 100자 초과
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 CATEGORY_CREATE_FORBIDDEN`: 카테고리를 생성할 권한이 없는 경우
          - `409 CATEGORY_ALREADY_EXISTS`: 동일한 이름의 카테고리가 이미 존재하는 경우
          - `409 CONCURRENT_REQUEST_CONFLICT`: 동일한 카테고리 생성 요청이 동시에 처리되어 충돌이 발생한 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
      requestBody =
          @RequestBody(
              description = "카테고리 생성 요청 본문",
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = CategoryCreateRequest.class),
                      examples =
                          @ExampleObject(
                              name = "카테고리 생성 요청",
                              value =
                                  """
                                  {
                                    "name": "전공"
                                  }
                                  """))))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "카테고리 생성 성공 (data 필드 없이 success와 meta만 반환)",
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
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "400",
        description = "카테고리 이름 유효성 검증 실패",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_CATEGORY_NAME",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_CATEGORY_NAME",
                                "message": "카테고리 이름이 형식 또는 유효성 검증 조건을 충족하지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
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
        description = "카테고리 생성 권한 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "CATEGORY_CREATE_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "CATEGORY_CREATE_FORBIDDEN",
                                "message": "카테고리를 생성할 권한이 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "409",
        description = "동일한 카테고리 이름 중복 또는 동시 요청 충돌",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples = {
                  @ExampleObject(
                      name = "CATEGORY_ALREADY_EXISTS",
                      summary = "동일한 이름의 카테고리가 이미 존재하는 경우",
                      value =
                          """
                          {
                            "success": false,
                            "error": {
                              "code": "CATEGORY_ALREADY_EXISTS",
                              "message": "동일한 이름의 카테고리가 이미 존재합니다."
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-06T10:00:00Z"
                            }
                          }
                          """),
                  @ExampleObject(
                      name = "CONCURRENT_REQUEST_CONFLICT",
                      summary = "카테고리 생성 요청이 동시에 처리되어 충돌한 경우",
                      value =
                          """
                          {
                            "success": false,
                            "error": {
                              "code": "CONCURRENT_REQUEST_CONFLICT",
                              "message": "카테고리 생성 요청이 동시에 처리되어 충돌이 발생했습니다."
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-06T10:00:00Z"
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
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """)))
  })
  CommonResponse<Void> createCategory(
      @Parameter(hidden = true) String userId,
      @Valid CategoryCreateRequest requestBody,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 인증된 사용자의 공부 카테고리 목록을 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param request HTTP 요청
   * @return 공부 카테고리 목록 응답
   */
  @Operation(
      summary = "카테고리 목록 조회",
      description =
          """
          Access Token으로 인증된 사용자 본인의 공부 카테고리 목록을 조회합니다.

          ### 요청 조건
          - `GET /api/v1/category`
          - `Authorization: Bearer {accessToken}` 헤더가 필요하며 사용자 ID는 인증된 Access Token에서 확인합니다.
          - Path, Query, Body 입력값은 없습니다.

          ### 처리 기준
          - 인증된 사용자 본인이 등록한 공부 카테고리만 조회합니다.
          - 카테고리 목록은 `categoryId` 오름차순(등록 순)으로 정렬되어 반환됩니다.

          ### 응답 및 프론트 연동
          - HTTP 200 응답의 `data.category` 배열에 각 카테고리의 `categoryId`(카테고리 ID), `name`(공부 카테고리 이름)과 `todoCount`(해당 카테고리에 속한 본인 소유의 삭제되지 않은 To-do 개수)가 포함됩니다.
          - 등록된 카테고리가 없는 경우 빈 배열(`"category": []`)을 반환하며, 연결된 미삭제 To-do가 없는 카테고리의 `todoCount`는 `0`으로 반환됩니다.
          - 조회된 `categoryId`는 카테고리 수정·삭제 요청의 경로 변수로 사용하고, `name`은 To-do 생성·수정 시 `name` 필드 값으로 사용합니다.

          ### 오류 코드
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 CATEGORY_VIEW_FORBIDDEN`: 카테고리 목록을 조회할 권한이 없는 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "카테고리 목록 조회 성공",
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
                              "data": {
                                "category": [
                                  {
                                    "categoryId": 1,
                                    "name": "전공",
                                    "todoCount": 4
                                  }
                                ]
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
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
        description = "카테고리 목록 조회 권한 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "CATEGORY_VIEW_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "CATEGORY_VIEW_FORBIDDEN",
                                "message": "카테고리 목록을 조회할 권한이 없습니다."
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
  CommonResponse<CategoryListResponse> getCategories(
      @Parameter(hidden = true) String userId,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 인증된 사용자의 공부 카테고리를 수정한다.
   *
   * @param userId 인증된 사용자 ID
   * @param categoryId 수정할 카테고리 ID
   * @param requestBody 카테고리 수정 요청 본문
   * @param request HTTP 요청
   * @return 데이터가 없는 성공 응답
   */
  @Operation(
      summary = "카테고리 수정",
      description =
          """
          Access Token으로 인증된 사용자가 본인 소유의 공부 카테고리 이름을 수정합니다.

          ### 요청 조건
          - `PATCH /api/v1/category/{categoryId}` (`Content-Type: application/json`)
          - `Authorization: Bearer {accessToken}` 헤더가 필요하며 사용자 ID는 인증된 Access Token에서 확인합니다.
          - Path Parameter로 수정할 `categoryId`를 전달하며 Query 입력값은 없습니다.
          - `categoryId` (Path): 수정할 카테고리 ID로 `1` 이상의 양의 정수여야 합니다.
          - `name` (Body): 변경할 공부 카테고리 이름으로 필수값이며 빈 문자열·공백만 있는 문자열·앞뒤 공백(줄 바꿈 없는 공백 포함)을 허용하지 않고 유니코드 코드 포인트 기준 1~100자여야 합니다.
          - `categoryId`가 올바르지 않거나 요청 본문 누락·`name` 검증 조건 실패 시 `400 INVALID_REQUEST`를 반환합니다.

          ### 처리 기준
          - 대상 카테고리가 존재하지 않으면 `404 CATEGORY_NOT_FOUND`를 반환합니다.
          - 다른 사용자가 등록한 카테고리는 수정할 수 없으며 `403 CATEGORY_UPDATE_FORBIDDEN`을 반환합니다.
          - 기존 이름과 동일하거나 동일 사용자 내에 이미 존재하는 이름으로 변경하려 하면 `409 CATEGORY_ALREADY_EXISTS`를 반환합니다.
          - 수정 시각(`updated_at`)은 서버 UTC 시각 기준으로 갱신되며, 동일 카테고리에 대한 동시 수정 경합이 감지되면 `409 CATEGORY_UPDATE_CONFLICT`로 차단합니다.
          - 카테고리 이름이 수정되면 해당 카테고리 이름을 참조하던 사용자의 삭제되지 않은 To-do들의 카테고리 이름(`name`)도 새 이름으로 함께 변경됩니다.

          ### 응답 및 프론트 연동
          - HTTP 200 응답으로 `data` 필드 없이 `success: true`와 `meta`(`requestId`, `timestamp`)만 반환합니다.

          ### 오류 코드
          - `400 INVALID_REQUEST`: `categoryId` 형식 오류·양의 정수 아님, 요청 본문 누락 또는 `name` 유효성 검증 실패
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 CATEGORY_UPDATE_FORBIDDEN`: 다른 사용자가 등록한 카테고리를 수정하려 한 경우
          - `404 CATEGORY_NOT_FOUND`: 요청한 카테고리가 존재하지 않는 경우
          - `409 CATEGORY_ALREADY_EXISTS`: 동일한 이름의 카테고리가 이미 존재하는 경우
          - `409 CATEGORY_UPDATE_CONFLICT`: 동일한 카테고리에 대한 동시 수정 요청으로 충돌이 발생한 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
      requestBody =
          @RequestBody(
              description = "카테고리 수정 요청 본문",
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = CategoryUpdateRequest.class),
                      examples =
                          @ExampleObject(
                              name = "카테고리 수정 요청",
                              value =
                                  """
                                  {
                                    "name": "교양"
                                  }
                                  """))))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "카테고리 수정 성공 (data 필드 없이 success와 meta만 반환)",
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
                                "timestamp": "2026-10-06T10:00:00Z"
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
        description = "Access Token 인증 실패",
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
        description = "카테고리 수정 권한 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "CATEGORY_UPDATE_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "CATEGORY_UPDATE_FORBIDDEN",
                                "message": "다른 사용자가 등록한 카테고리를 수정할 권한이 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "404",
        description = "요청한 카테고리가 존재하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "CATEGORY_NOT_FOUND",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "CATEGORY_NOT_FOUND",
                                "message": "요청한 카테고리가 존재하지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "409",
        description = "동일한 카테고리 이름 중복 또는 동시 수정 요청 충돌",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples = {
                  @ExampleObject(
                      name = "CATEGORY_ALREADY_EXISTS",
                      summary = "동일한 이름의 카테고리가 이미 존재하는 경우",
                      value =
                          """
                          {
                            "success": false,
                            "error": {
                              "code": "CATEGORY_ALREADY_EXISTS",
                              "message": "동일한 이름의 카테고리가 이미 존재합니다."
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-06T10:00:00Z"
                            }
                          }
                          """),
                  @ExampleObject(
                      name = "CATEGORY_UPDATE_CONFLICT",
                      summary = "동일한 카테고리에 대한 동시 수정 요청으로 충돌한 경우",
                      value =
                          """
                          {
                            "success": false,
                            "error": {
                              "code": "CATEGORY_UPDATE_CONFLICT",
                              "message": "동일한 카테고리에 대한 동시 수정 요청으로 충돌이 발생했습니다."
                            },
                            "meta": {
                              "requestId": "req_01J9ABCDEF",
                              "timestamp": "2026-10-06T10:00:00Z"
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
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """)))
  })
  CommonResponse<Void> updateCategory(
      @Parameter(hidden = true) String userId,
      @Parameter(description = "카테고리 ID", example = "1", required = true) Long categoryId,
      @Valid CategoryUpdateRequest requestBody,
      @Parameter(hidden = true) HttpServletRequest request);

  /**
   * 인증된 사용자의 공부 카테고리를 삭제한다.
   *
   * @param userId 인증된 사용자 ID
   * @param categoryId 삭제할 카테고리 ID
   * @param request HTTP 요청
   * @return 데이터가 없는 성공 응답
   */
  @Operation(
      summary = "카테고리 삭제",
      description =
          """
          Access Token으로 인증된 사용자가 본인 소유의 공부 카테고리를 삭제합니다.

          ### 요청 조건
          - `DELETE /api/v1/category/{categoryId}`
          - `Authorization: Bearer {accessToken}` 헤더가 필요하며 사용자 ID는 인증된 Access Token에서 확인합니다.
          - Path Parameter로 삭제할 `categoryId`를 전달하며 Query, Body 입력값은 없습니다.
          - `categoryId` (Path): 삭제할 카테고리 ID로 `1` 이상의 양의 정수여야 하며 정수가 아니거나 `0` 이하인 경우 `400 INVALID_CATEGORY_ID`를 반환합니다.

          ### 처리 기준
          - 대상 카테고리가 존재하지 않으면 `404 CATEGORY_NOT_FOUND`를 반환합니다.
          - 다른 사용자가 등록한 카테고리는 삭제할 수 없으며 `403 CATEGORY_DELETE_FORBIDDEN`을 반환합니다.
          - 동일한 카테고리에 대한 동시 삭제 요청으로 이미 삭제된 상태가 감지되면 `409 CATEGORY_DELETE_CONFLICT`를 반환합니다.
          - 카테고리가 삭제되면 해당 카테고리를 참조하던 사용자의 삭제되지 않은 To-do들의 카테고리 이름(`name`)은 빈 문자열(`""`)로 초기화되어 조회 시 빈 문자열로 반환됩니다.

          ### 응답 및 프론트 연동
          - HTTP 200 응답으로 `data` 필드 없이 `success: true`와 `meta`(`requestId`, `timestamp`)만 반환합니다.

          ### 오류 코드
          - `400 INVALID_CATEGORY_ID`: `categoryId`가 양의 정수가 아니거나 유효한 ID 형식이 아닌 경우
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `403 CATEGORY_DELETE_FORBIDDEN`: 다른 사용자가 등록한 카테고리를 삭제하려 한 경우
          - `404 CATEGORY_NOT_FOUND`: 요청한 카테고리가 존재하지 않는 경우
          - `409 CATEGORY_DELETE_CONFLICT`: 동일한 카테고리에 대한 동시 삭제 요청으로 충돌이 발생한 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "카테고리 삭제 성공 (data 필드 없이 success와 meta만 반환)",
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
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "400",
        description = "유효하지 않은 카테고리 ID",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "INVALID_CATEGORY_ID",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "INVALID_CATEGORY_ID",
                                "message": "categoryId가 올바르지 않거나 유효한 ID 형식이 아닙니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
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
        description = "카테고리 삭제 권한 없음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "CATEGORY_DELETE_FORBIDDEN",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "CATEGORY_DELETE_FORBIDDEN",
                                "message": "다른 사용자가 등록한 카테고리를 삭제할 권한이 없습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "404",
        description = "요청한 카테고리가 존재하지 않음",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "CATEGORY_NOT_FOUND",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "CATEGORY_NOT_FOUND",
                                "message": "요청한 카테고리가 존재하지 않습니다."
                              },
                              "meta": {
                                "requestId": "req_01J9ABCDEF",
                                "timestamp": "2026-10-06T10:00:00Z"
                              }
                            }
                            """))),
    @ApiResponse(
        responseCode = "409",
        description = "동일한 카테고리에 대한 동시 삭제 요청 충돌",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class),
                examples =
                    @ExampleObject(
                        name = "CATEGORY_DELETE_CONFLICT",
                        value =
                            """
                            {
                              "success": false,
                              "error": {
                                "code": "CATEGORY_DELETE_CONFLICT",
                                "message": "동일한 카테고리에 대한 동시 삭제 요청으로 충돌이 발생했습니다."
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
  CommonResponse<Void> deleteCategory(
      @Parameter(hidden = true) String userId,
      @Parameter(description = "카테고리 ID", example = "1", required = true) Long categoryId,
      @Parameter(hidden = true) HttpServletRequest request);
}
