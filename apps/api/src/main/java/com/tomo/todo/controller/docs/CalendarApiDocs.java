package com.tomo.todo.controller.docs;

import com.tomo.common.openapi.OpenApiConfig;
import com.tomo.common.response.CommonResponse;
import com.tomo.common.response.ErrorResponse;
import com.tomo.todo.dto.response.TodoCalendarResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import org.springframework.http.MediaType;

/** 캘린더 기능 명세. */
@Tag(name = "Calendar", description = "캘린더 To-do 조회 API")
public interface CalendarApiDocs {

  /**
   * 인증된 사용자의 캘린더 To-do 목록을 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param startDate 조회 시작일
   * @param endDate 조회 종료일
   * @param request HTTP 요청
   * @return 캘린더 조회 응답
   */
  @Operation(
      summary = "캘린더 조회",
      description =
          """
          Access Token으로 인증된 사용자의 삭제되지 않은 To-do 목록을 조회 시작일과 종료일 기간에 따라 캘린더 형식으로 조회합니다.

          ### 요청 조건
          - `GET /api/v1/calendar` 엔드포인트이며 `Authorization: Bearer {accessToken}` 헤더 인증이 필요합니다.
          - 사용자 ID는 인증된 Access Token에서 확인하며 Path Parameter와 Request Body 입력값은 없습니다.
          - `startDate`(Query, 필수)는 `YYYY-MM-DD` 형식의 조회 시작일이며 미전달되거나 형식이 올바르지 않으면 `400 INVALID_REQUEST`를 반환합니다.
          - `endDate`(Query, 필수)는 `YYYY-MM-DD` 형식의 조회 종료일이며 미전달되거나 형식이 올바르지 않거나 `startDate`보다 이전 날짜(`startDate > endDate`)이면 `400 INVALID_REQUEST`를 반환합니다.

          ### 처리 기준
          - 마감일(`dueDate`)이 `startDate` 이상이고 `endDate` 이하인 본인의 삭제되지 않은 To-do만 조회합니다.
          - 결과는 마감일 오름차순(`dueDate ASC`)으로 정렬하며 동일한 날짜 내에서는 생성일시 최신순, 동률 시 우선순위 높은 순으로 정렬합니다.

          ### 응답 및 프론트 연동
          - HTTP 200 응답의 `data.todo` 배열에 To-do 식별자(`todoId`), 기준 날짜(`date`), 제목(`title`), 완료 여부(`isCompleted`)가 포함된 객체 목록을 반환합니다.
          - 조회 기간 내 해당하는 To-do가 없는 경우 빈 배열(`"todo": []`)을 반환합니다.

          ### 오류 코드
          - `400 INVALID_REQUEST`: `startDate` 또는 `endDate` 누락, 날짜 형식 오류 또는 조회 시작일이 종료일보다 늦은 경우
          - `401 INVALID_ACCESS_TOKEN`: Access Token이 없거나 형식이 올바르지 않거나 만료·폐기된 경우
          - `500 INTERNAL_SERVER_ERROR`: 서버 내부 처리 오류
          """,
      security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "캘린더 조회 성공",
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
                                "todo": [
                                  {
                                    "todoId": 1,
                                    "date": "2026-10-06",
                                    "title": "공부공부",
                                    "isCompleted": true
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
  CommonResponse<TodoCalendarResponse> getCalendarTodos(
      @Parameter(hidden = true) String userId,
      @Parameter(description = "조회 시작일 (ISO 8601)", example = "2026-10-01", required = true)
          LocalDate startDate,
      @Parameter(description = "조회 종료일 (ISO 8601)", example = "2026-10-31", required = true)
          LocalDate endDate,
      @Parameter(hidden = true) HttpServletRequest request);
}
