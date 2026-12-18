package com.tomo.common.openapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomo.category.controller.CategoryController;
import com.tomo.category.service.CategoryFacade;
import com.tomo.focus.controller.FocusController;
import com.tomo.focus.service.FocusFacade;
import com.tomo.user.controller.AuthController;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.webmvc.api.OpenApiWebMvcResource;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;

class OpenApiResponseSchemaTest {

  @Test
  @DisplayName("성공 응답에 예시만 있어 스키마가 비어 있으면 반환 타입 CommonResponse 스키마를 자동 연결한다")
  void populatesMissingSuccessResponseSchemaFromReturnType() throws Exception {
    // given
    OpenApiConfig config = new OpenApiConfig();
    OpenAPI openApi = config.tomoOpenApi();
    OperationCustomizer operationCustomizer = config.returnTypeResponseSchemaCustomizer();
    OpenApiCustomizer openApiCustomizer = config.registerResolvedReturnSchemasCustomizer();
    Method getCategories =
        CategoryController.class.getMethod("getCategories", String.class, HttpServletRequest.class);
    HandlerMethod handlerMethod = new HandlerMethod(new DummyBean(), getCategories);
    Operation operation =
        new Operation()
            .responses(
                new ApiResponses()
                    .addApiResponse(
                        "200",
                        new ApiResponse()
                            .description("카테고리 목록 조회 성공")
                            .content(
                                new Content().addMediaType("application/json", new MediaType()))));

    // when
    operationCustomizer.customize(operation, handlerMethod);
    openApiCustomizer.customise(openApi);

    // then
    Schema<?> responseSchema =
        operation.getResponses().get("200").getContent().get("application/json").getSchema();
    assertThat(responseSchema).isNotNull();
    assertThat(responseSchema.get$ref())
        .isEqualTo("#/components/schemas/CommonResponseCategoryListResponse");
    assertThat(openApi.getComponents().getSchemas())
        .containsKeys(
            "CommonResponseCategoryListResponse",
            "CategoryListResponse",
            "CategoryItemResponse",
            "ResponseMeta");
    Schema<?> wrapperSchema =
        openApi.getComponents().getSchemas().get("CommonResponseCategoryListResponse");
    assertThat(wrapperSchema.getProperties()).containsKeys("success", "data", "meta");
  }

  @Test
  @DisplayName("CommonResponse<Void> 성공 응답 스키마는 data 필드를 제외하고 success와 meta만 노출한다")
  void omitsDataPropertyForCommonResponseVoid() throws Exception {
    // given
    OpenApiConfig config = new OpenApiConfig();
    OpenAPI openApi = config.tomoOpenApi();
    OperationCustomizer operationCustomizer = config.returnTypeResponseSchemaCustomizer();
    OpenApiCustomizer openApiCustomizer = config.registerResolvedReturnSchemasCustomizer();
    Method deleteCategory =
        CategoryController.class.getMethod(
            "deleteCategory", String.class, Long.class, HttpServletRequest.class);
    HandlerMethod handlerMethod = new HandlerMethod(new DummyBean(), deleteCategory);
    Operation operation =
        new Operation()
            .responses(
                new ApiResponses()
                    .addApiResponse(
                        "200",
                        new ApiResponse()
                            .description("카테고리 삭제 성공")
                            .content(
                                new Content().addMediaType("application/json", new MediaType()))));

    // when
    operationCustomizer.customize(operation, handlerMethod);
    openApiCustomizer.customise(openApi);

    // then
    Schema<?> responseSchema =
        operation.getResponses().get("200").getContent().get("application/json").getSchema();
    assertThat(responseSchema).isNotNull();
    assertThat(responseSchema.get$ref()).isEqualTo("#/components/schemas/CommonResponseVoid");
    Schema<?> voidWrapper = openApi.getComponents().getSchemas().get("CommonResponseVoid");
    assertThat(voidWrapper.getProperties()).containsOnlyKeys("success", "meta");
  }

  @Test
  @DisplayName("oneOf 응답 타입을 감싼 CommonResponse도 모든 하위 후보 스키마와 함께 등록된다")
  void registersOneOfSubSchemasForSocialLoginResponse() throws Exception {
    // given
    OpenApiConfig config = new OpenApiConfig();
    OpenAPI openApi = config.tomoOpenApi();
    OperationCustomizer operationCustomizer = config.returnTypeResponseSchemaCustomizer();
    OpenApiCustomizer openApiCustomizer = config.registerResolvedReturnSchemasCustomizer();
    Method google =
        AuthController.class.getMethod(
            "google", com.tomo.user.dto.request.GoogleLoginRequest.class, HttpServletRequest.class);
    HandlerMethod handlerMethod = new HandlerMethod(new DummyBean(), google);
    Operation operation =
        new Operation()
            .responses(
                new ApiResponses()
                    .addApiResponse(
                        "200",
                        new ApiResponse()
                            .description("소셜 로그인 성공")
                            .content(
                                new Content().addMediaType("application/json", new MediaType()))));

    // when
    operationCustomizer.customize(operation, handlerMethod);
    openApiCustomizer.customise(openApi);

    // then
    Schema<?> responseSchema =
        operation.getResponses().get("200").getContent().get("application/json").getSchema();
    assertThat(responseSchema).isNotNull();
    assertThat(responseSchema.get$ref())
        .isEqualTo("#/components/schemas/CommonResponseSocialLoginResponse");
    assertThat(openApi.getComponents().getSchemas())
        .containsKeys(
            "CommonResponseSocialLoginResponse",
            "SocialLoginResponse",
            "SignupPendingResponse",
            "AuthenticatedUserResponse",
            "ResponseMeta");
  }

  @Test
  @DisplayName("실제 springdoc /v3/api-docs 출력에서 GET·POST 카테고리 200 응답에 반환 타입 스키마와 예시가 함께 포함된다")
  void includesReturnTypeSchemaInRealSpringDocOpenApiJson() {
    // given
    WebApplicationContextRunner runner =
        new WebApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    HttpMessageConvertersAutoConfiguration.class,
                    WebMvcAutoConfiguration.class,
                    DispatcherServletAutoConfiguration.class,
                    SpringDocConfiguration.class,
                    SpringDocWebMvcConfiguration.class))
            .withUserConfiguration(OpenApiConfig.class, CategoryDocsTestConfig.class)
            .withPropertyValues("springdoc.api-docs.enabled=true");

    // when
    runner.run(
        context -> {
          assertThat(context).hasNotFailed();
          OpenApiWebMvcResource resource = context.getBean(OpenApiWebMvcResource.class);
          MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v3/api-docs");
          byte[] bytes = resource.openapiJson(request, "/v3/api-docs", Locale.KOREA);
          JsonNode spec = new ObjectMapper().readTree(new String(bytes, StandardCharsets.UTF_8));

          // then
          JsonNode getCategoryContent =
              spec.path("paths")
                  .path("/api/v1/category")
                  .path("get")
                  .path("responses")
                  .path("200")
                  .path("content");
          assertThat(getCategoryContent.has("*/*")).isFalse();
          JsonNode getCategory200 = getCategoryContent.path("application/json");
          assertThat(getCategory200.path("schema").path("$ref").asText())
              .isEqualTo("#/components/schemas/CommonResponseCategoryListResponse");
          assertThat(getCategory200.has("example") || getCategory200.path("examples").size() >= 1)
              .isTrue();
          assertThat(
                  spec.path("components")
                      .path("schemas")
                      .path("CommonResponseCategoryListResponse")
                      .path("properties")
                      .has("data"))
              .isTrue();

          JsonNode postCategoryContent =
              spec.path("paths")
                  .path("/api/v1/category")
                  .path("post")
                  .path("responses")
                  .path("200")
                  .path("content");
          assertThat(postCategoryContent.has("*/*")).isFalse();
          JsonNode postCategory200 = postCategoryContent.path("application/json");
          assertThat(postCategory200.path("schema").path("$ref").asText())
              .isEqualTo("#/components/schemas/CommonResponseVoid");
          assertThat(postCategory200.has("example") || postCategory200.path("examples").size() >= 1)
              .isTrue();
          JsonNode voidProperties =
              spec.path("components").path("schemas").path("CommonResponseVoid").path("properties");
          assertThat(voidProperties.has("success")).isTrue();
          assertThat(voidProperties.has("meta")).isTrue();
          assertThat(voidProperties.has("data")).isFalse();
        });
  }

  @Test
  @DisplayName("실제 springdoc /v3/api-docs 출력에서 활성 집중 세션 응답의 ActiveSessionResponse 하위 속성이 등록된다")
  void includesActiveFocusSessionChildSchemaInRealSpringDocOpenApiJson() {
    // given
    WebApplicationContextRunner runner =
        new WebApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    HttpMessageConvertersAutoConfiguration.class,
                    WebMvcAutoConfiguration.class,
                    DispatcherServletAutoConfiguration.class,
                    SpringDocConfiguration.class,
                    SpringDocWebMvcConfiguration.class))
            .withUserConfiguration(OpenApiConfig.class, FocusDocsTestConfig.class)
            .withPropertyValues("springdoc.api-docs.enabled=true");

    // when
    runner.run(
        context -> {
          assertThat(context).hasNotFailed();
          OpenApiWebMvcResource resource = context.getBean(OpenApiWebMvcResource.class);
          MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v3/api-docs");
          byte[] bytes = resource.openapiJson(request, "/v3/api-docs", Locale.KOREA);
          JsonNode spec = new ObjectMapper().readTree(new String(bytes, StandardCharsets.UTF_8));

          // then
          JsonNode sessionProperty =
              spec.path("components")
                  .path("schemas")
                  .path("FocusSessionActiveResponse")
                  .path("properties")
                  .path("session");
          assertThat(sessionProperty.has("type")).isFalse();
          assertThat(sessionProperty.has("$ref")).isFalse();
          assertThat(sessionProperty.path("oneOf")).hasSize(2);
          assertThat(sessionProperty.path("oneOf").get(0).path("$ref").asText())
              .isEqualTo("#/components/schemas/ActiveSessionResponse");
          assertThat(sessionProperty.path("oneOf").get(1).path("type").asText()).isEqualTo("null");
          JsonNode activeSessionProperties =
              spec.path("components")
                  .path("schemas")
                  .path("ActiveSessionResponse")
                  .path("properties");
          assertThat(activeSessionProperties.has("todoId")).isTrue();
          assertThat(activeSessionProperties.has("todoTitle")).isTrue();
          assertThat(activeSessionProperties.has("categoryName")).isTrue();

          JsonNode listParams =
              spec.path("paths")
                  .path("/api/v1/focus-sessions/sessionList")
                  .path("get")
                  .path("parameters");
          assertThat(listParams.toString()).contains("\"name\":\"todoId\"");
          assertThat(listParams.toString()).contains("\"name\":\"period\"");

          JsonNode list200Schema =
              spec.path("paths")
                  .path("/api/v1/focus-sessions/sessionList")
                  .path("get")
                  .path("responses")
                  .path("200")
                  .path("content")
                  .path("application/json")
                  .path("schema");
          assertThat(list200Schema.path("$ref").asText())
              .isEqualTo("#/components/schemas/CommonResponseFocusSessionListResponse");
          JsonNode listResponseProperties =
              spec.path("components")
                  .path("schemas")
                  .path("FocusSessionListResponse")
                  .path("properties");
          assertThat(listResponseProperties.has("totalElements")).isTrue();
          assertThat(listResponseProperties.has("completedCount")).isTrue();
          JsonNode listItemProperties =
              spec.path("components")
                  .path("schemas")
                  .path("FocusSessionItemResponse")
                  .path("properties");
          assertThat(listItemProperties.has("sessionId")).isTrue();
          assertThat(listItemProperties.has("status")).isTrue();
          assertThat(listItemProperties.has("focusMinutes")).isTrue();
          assertThat(listItemProperties.has("breakMinutes")).isTrue();
          assertThat(listItemProperties.has("repeatCount")).isTrue();
          assertThat(listItemProperties.has("currentCount")).isTrue();
          assertThat(listItemProperties.has("totalFocusMinutes")).isTrue();
          assertThat(listItemProperties.has("todoTitle")).isTrue();
          assertThat(listItemProperties.has("recordId")).isTrue();
          assertThat(listItemProperties.has("reflection")).isTrue();
          assertThat(listItemProperties.has("startedAt")).isTrue();
          assertThat(listItemProperties.has("endedAt")).isTrue();

          JsonNode detail200Schema =
              spec.path("paths")
                  .path("/api/v1/focus-sessions/sessionList/{sessionId}")
                  .path("get")
                  .path("responses")
                  .path("200")
                  .path("content")
                  .path("application/json")
                  .path("schema");
          assertThat(detail200Schema.path("$ref").asText())
              .isEqualTo("#/components/schemas/CommonResponseFocusSessionDetailResponse");
          JsonNode detailProperties =
              spec.path("components")
                  .path("schemas")
                  .path("FocusSessionDetailResponse")
                  .path("properties");
          assertThat(detailProperties.has("sessionId")).isTrue();
          assertThat(detailProperties.has("status")).isTrue();
          assertThat(detailProperties.has("focusMinutes")).isTrue();
          assertThat(detailProperties.has("breakMinutes")).isTrue();
          assertThat(detailProperties.has("repeatCount")).isTrue();
          assertThat(detailProperties.has("currentCount")).isTrue();
          assertThat(detailProperties.has("totalFocusMinutes")).isTrue();
          assertThat(detailProperties.has("totalPausedMinutes")).isTrue();
          assertThat(detailProperties.has("totalBreakMinutes")).isTrue();
          assertThat(detailProperties.has("todoId")).isTrue();
          assertThat(detailProperties.has("todoTitle")).isTrue();
          assertThat(detailProperties.has("recordId")).isTrue();
          assertThat(detailProperties.has("startedAt")).isTrue();
          assertThat(detailProperties.has("endedAt")).isTrue();
        });
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(SpringDocConfigProperties.class)
  static class FocusDocsTestConfig {

    @Bean
    FocusController focusController() {
      return new FocusController(mock(FocusFacade.class));
    }
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(SpringDocConfigProperties.class)
  static class CategoryDocsTestConfig {

    @Bean
    CategoryController categoryController() {
      return new CategoryController(mock(CategoryFacade.class));
    }
  }

  static final class DummyBean {}
}
