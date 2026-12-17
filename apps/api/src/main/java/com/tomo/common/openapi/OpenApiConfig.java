package com.tomo.common.openapi;

import com.tomo.common.response.CommonResponse;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.converter.ResolvedSchema;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.tags.Tag;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ResponseEntity;
import org.springframework.web.method.HandlerMethod;

/** TOMO API 문서의 공통 정보, 인증 스키마, 태그 순서와 응답 스키마 보완을 설정한다. */
@Configuration
public class OpenApiConfig {
  /** Refresh Token 인증을 위한 Bearer Security Scheme 이름. */
  public static final String REFRESH_BEARER_AUTH = "refreshBearerAuth";

  /** Access JWT 또는 가입 전용 Signup JWT 인증에 사용하는 Bearer Security Scheme 이름. */
  public static final String BEARER_AUTH = "bearerAuth";

  private static final String API_DESCRIPTION =
      """
      뽀모도로 집중 타이머와 To-do·학습 기록·회고·통계·알림을 제공하는 TOMO 백엔드 REST API 명세입니다.

      ### 공통 규격
      - **Base URL**: `/api/v1`
      - **Content-Type**: 기본 `application/json`이며 파일 업로드 API는 `multipart/form-data`를 사용합니다.
      - **시간 기준**: 날짜·시각은 ISO 8601 형식을 사용하며 서버 저장 및 `meta.timestamp` 기준은 UTC(`Z`)입니다.
      - **페이지네이션**: 목록 API는 `page`(0부터 시작), `size` 파라미터를 사용합니다.

      ### 인증 방식
      - **Access Token (`bearerAuth`)**: `Authorization: Bearer {accessToken}` 헤더로 전달하며 유효기간은 1시간입니다.
      - **Signup Token (`bearerAuth`)**: 소셜 인증 직후 가입 미완료(`PENDING`) 회원의 최초 프로필 등록·닉네임 중복 확인 전용 토큰이며 유효기간은 10분입니다.
      - **Refresh Token (`refreshBearerAuth`)**: `Authorization: Bearer {refreshToken}` 헤더로 토큰 재발급 시 사용하며 유효기간은 7일이고 재발급마다 회전 연장됩니다.
      - 토큰은 HttpOnly 쿠키를 사용하지 않고 응답 본문으로 전달합니다.

      ### 공통 응답 형식
      - **성공 응답**: `{"success": true, "data": { ... }, "meta": {"requestId": "req_01J9ABCDEF", "timestamp": "2026-10-13T10:00:00Z"}}` 구조이며 데이터가 없는 성공 응답에서는 `data` 필드를 생략합니다.
      - **오류 응답**: `{"success": false, "error": {"code": "ERROR_CODE", "message": "오류 메시지"}, "meta": {"requestId": "req_01J9ABCDEF", "timestamp": "2026-10-13T10:00:00Z"}}` 구조입니다.
      """;

  private final Map<String, Schema<?>> resolvedReturnSchemas = new ConcurrentHashMap<>();

  /**
   * API 문서의 공통 정보, 태그 순서와 Access JWT 및 Refresh Bearer 인증 방식을 구성한다.
   *
   * @return TOMO OpenAPI 문서 설정
   */
  @Bean
  public OpenAPI tomoOpenApi() {
    return new OpenAPI()
        .info(new Info().title("TOMO API").description(API_DESCRIPTION).version("v1"))
        .tags(
            List.of(
                new Tag().name("Auth").description("Google·Kakao 소셜 로그인, 토큰 재발급 및 로그아웃 API"),
                new Tag().name("User").description("회원 계정, 프로필 및 알림·푸시 설정 API"),
                new Tag().name("Category").description("공부 카테고리 관리 API"),
                new Tag().name("Todo").description("To-do 관리 API"),
                new Tag().name("Calendar").description("캘린더 To-do 조회 API"),
                new Tag().name("Focus Session").description("개인 집중 세션 관리 API"),
                new Tag().name("Focus Record").description("집중 회고 관리 API"),
                new Tag().name("Focus Statistics").description("기간별 집중 통계 조회 API"),
                new Tag().name("Notification").description("알림 조회 및 읽음 처리 API")))
        .components(
            new Components()
                .addSecuritySchemes(
                    BEARER_AUTH,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description(
                            "일반 회원 API는 Access Token을 사용하며, "
                                + "최초 프로필 등록은 Signup Token을, "
                                + "닉네임 중복 확인은 가입 상태에 따라 둘 중 하나를 사용합니다."))
                .addSecuritySchemes(
                    REFRESH_BEARER_AUTH,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("opaque")
                        .description(
                            "토큰 재발급 API(`/api/v1/auth/refresh`)에서 사용하는 Refresh Token입니다.")));
  }

  /**
   * 성공 응답에 예시만 선언되어 스키마가 누락된 경우 실제 반환 타입의 OpenAPI 스키마를 자동 연결한다.
   *
   * @return 성공 응답 반환 타입 스키마 보완기
   */
  @Bean
  public OperationCustomizer returnTypeResponseSchemaCustomizer() {
    return (Operation operation, HandlerMethod handlerMethod) -> {
      ApiResponses responses = operation.getResponses();
      if (responses == null) {
        return operation;
      }
      Type returnType = unwrapReturnType(handlerMethod.getMethod().getGenericReturnType());
      if (returnType == Void.TYPE || returnType == Void.class) {
        return operation;
      }
      ResolvedSchema resolvedSchema = null;
      for (Map.Entry<String, ApiResponse> entry : responses.entrySet()) {
        if (!entry.getKey().startsWith("2")) {
          continue;
        }
        Content content = entry.getValue().getContent();
        if (content == null) {
          continue;
        }
        if (content.containsKey(org.springframework.http.MediaType.APPLICATION_JSON_VALUE)
            && content.containsKey(org.springframework.http.MediaType.ALL_VALUE)) {
          MediaType jsonMediaType =
              content.get(org.springframework.http.MediaType.APPLICATION_JSON_VALUE);
          MediaType wildcardMediaType = content.get(org.springframework.http.MediaType.ALL_VALUE);
          if (!hasDefinedSchema(jsonMediaType.getSchema())
              && hasDefinedSchema(wildcardMediaType.getSchema())) {
            jsonMediaType.setSchema(wildcardMediaType.getSchema());
          }
          content.remove(org.springframework.http.MediaType.ALL_VALUE);
        }
        for (MediaType mediaType : content.values()) {
          if (hasDefinedSchema(mediaType.getSchema())) {
            continue;
          }
          if (resolvedSchema == null) {
            resolvedSchema = resolveReturnTypeSchema(returnType);
          }
          if (resolvedSchema != null && resolvedSchema.schema != null) {
            mediaType.setSchema(resolvedSchema.schema);
          }
        }
      }
      return operation;
    };
  }

  /**
   * 반환 타입에서 해석한 스키마들을 OpenAPI components.schemas에 등록한다.
   *
   * @return OpenAPI 스키마 등록 커스터마이저
   */
  @Bean
  public OpenApiCustomizer registerResolvedReturnSchemasCustomizer() {
    return (OpenAPI openApi) -> {
      Components components = openApi.getComponents();
      if (components == null) {
        components = new Components();
        openApi.setComponents(components);
      }
      Map<String, Schema> existing = components.getSchemas();
      for (Map.Entry<String, Schema<?>> entry : resolvedReturnSchemas.entrySet()) {
        if (existing == null || !existing.containsKey(entry.getKey())) {
          components.addSchemas(entry.getKey(), entry.getValue());
        }
      }
      Map<String, Schema> schemas = components.getSchemas();
      if (schemas != null) {
        Schema<?> voidSchema = schemas.get("CommonResponseVoid");
        if (voidSchema != null && voidSchema.getProperties() != null) {
          voidSchema.getProperties().remove("data");
          voidSchema.setDescription("데이터 본문이 없는 공통 성공 응답");
        }
        normalizeNullableRefProperties(schemas);
      }
    };
  }

  private static void normalizeNullableRefProperties(Map<String, Schema> schemas) {
    for (Schema<?> schema : schemas.values()) {
      Map<String, Schema> properties = schema.getProperties();
      if (properties == null || properties.isEmpty()) {
        continue;
      }
      for (Schema<?> property : properties.values()) {
        if (isBrokenNullableRef(property)) {
          String ref = property.get$ref();
          property.set$ref(null);
          property.setType(null);
          property.setTypes(null);
          property.setOneOf(
              List.of(new Schema<>().$ref(ref), new Schema<>().types(Set.of("null"))));
        }
      }
    }
  }

  private static boolean isBrokenNullableRef(Schema<?> property) {
    if (property == null || property.get$ref() == null) {
      return false;
    }
    return "null".equals(property.getType())
        || (property.getTypes() != null && property.getTypes().contains("null"));
  }

  private ResolvedSchema resolveReturnTypeSchema(Type returnType) {
    ResolvedSchema resolved =
        ModelConverters.getInstance()
            .resolveAsResolvedSchema(new AnnotatedType(returnType).resolveAsRef(true));
    if (resolved == null || resolved.schema == null) {
      return null;
    }
    if (resolved.referencedSchemas != null) {
      boolean isVoidCommonResponse = isCommonResponseOfVoid(returnType);
      for (Map.Entry<String, Schema> entry : resolved.referencedSchemas.entrySet()) {
        Schema<?> schema = entry.getValue();
        if (isVoidCommonResponse
            && "CommonResponseVoid".equals(entry.getKey())
            && schema.getProperties() != null) {
          schema.getProperties().remove("data");
          schema.setDescription("데이터 본문이 없는 공통 성공 응답");
        }
        resolvedReturnSchemas.putIfAbsent(entry.getKey(), schema);
      }
    }
    return resolved;
  }

  private static boolean hasDefinedSchema(Schema<?> schema) {
    if (schema == null) {
      return false;
    }
    return schema.get$ref() != null
        || schema.getType() != null
        || (schema.getTypes() != null && !schema.getTypes().isEmpty())
        || (schema.getProperties() != null && !schema.getProperties().isEmpty())
        || (schema.getOneOf() != null && !schema.getOneOf().isEmpty())
        || (schema.getAnyOf() != null && !schema.getAnyOf().isEmpty())
        || (schema.getAllOf() != null && !schema.getAllOf().isEmpty())
        || schema.getItems() != null;
  }

  private static Type unwrapReturnType(Type returnType) {
    if (returnType instanceof ParameterizedType parameterized
        && parameterized.getRawType() instanceof Class<?> rawClass
        && ResponseEntity.class.isAssignableFrom(rawClass)
        && parameterized.getActualTypeArguments().length == 1) {
      return parameterized.getActualTypeArguments()[0];
    }
    return returnType;
  }

  private static boolean isCommonResponseOfVoid(Type returnType) {
    if (returnType instanceof ParameterizedType parameterized
        && parameterized.getRawType() == CommonResponse.class
        && parameterized.getActualTypeArguments().length == 1) {
      return parameterized.getActualTypeArguments()[0] == Void.class;
    }
    return false;
  }
}
