package com.tomo.category.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tomo.category.service.command.CreateCategoryCommand;
import com.tomo.category.service.command.UpdateCategoryCommand;
import com.tomo.category.service.model.CategoryItemResult;
import com.tomo.category.service.model.CategoryListResult;
import com.tomo.common.auth.exception.AuthErrorCode;
import com.tomo.common.exception.BusinessException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CategoryFacadeTest {
  private static final String USER_ID = "user-id";
  private static final Long CATEGORY_ID = 1L;

  @Mock private CategoryCommandService categoryCommandService;
  @Mock private CategoryQueryService categoryQueryService;
  @Mock private CategoryTodoCountPort categoryTodoCountPort;

  private CategoryFacade facade;

  @BeforeEach
  void setUp() {
    facade =
        new CategoryFacade(
            categoryCommandService, categoryQueryService, categoryTodoCountPort, userId -> true);
  }

  @Test
  @DisplayName("유효한 사용자 ID와 카테고리 생성 요청이면 카테고리 생성 서비스를 호출한다")
  void createsCategory() {
    // given
    CreateCategoryCommand command = new CreateCategoryCommand(USER_ID, "전공");

    // when
    facade.createCategory(command);

    // then
    verify(categoryCommandService).createCategory(USER_ID, "전공");
  }

  @Test
  @DisplayName("사용자 ID가 null이면 INVALID_ACCESS_TOKEN으로 거부한다")
  void rejectsNullUserId() {
    // given
    CreateCategoryCommand command = new CreateCategoryCommand(null, "전공");

    // when
    Throwable thrown = catchThrowable(() -> facade.createCategory(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(AuthErrorCode.INVALID_ACCESS_TOKEN));

    verifyNoInteractions(categoryCommandService);
  }

  @Test
  @DisplayName("사용자 ID가 공백이면 INVALID_ACCESS_TOKEN으로 거부한다")
  void rejectsBlankUserId() {
    // given
    CreateCategoryCommand command = new CreateCategoryCommand("   ", "전공");

    // when
    Throwable thrown = catchThrowable(() -> facade.createCategory(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(AuthErrorCode.INVALID_ACCESS_TOKEN));

    verifyNoInteractions(categoryCommandService);
  }

  @Test
  @DisplayName("인증된 사용자는 본인의 공부 카테고리 목록과 카테고리별 미삭제 To-do 개수를 함께 조회한다")
  void returnsCategories() {
    // given
    CategoryListResult rawCategories =
        new CategoryListResult(
            List.of(new CategoryItemResult(1L, "전공"), new CategoryItemResult(2L, "교양")));
    when(categoryQueryService.getCategories(USER_ID)).thenReturn(rawCategories);
    when(categoryTodoCountPort.countActiveTodosByCategoryName(USER_ID, List.of("전공", "교양")))
        .thenReturn(Map.of("전공", 4L));

    // when
    CategoryListResult result = facade.getCategories(USER_ID);

    // then
    assertThat(result.categories())
        .containsExactly(
            new CategoryItemResult(1L, "전공", 4L), new CategoryItemResult(2L, "교양", 0L));
    verify(categoryQueryService).getCategories(USER_ID);
    verify(categoryTodoCountPort).countActiveTodosByCategoryName(USER_ID, List.of("전공", "교양"));
  }

  @Test
  @DisplayName("등록된 카테고리가 없으면 To-do 개수 집계를 호출하지 않고 빈 목록을 반환한다")
  void skipsTodoCountQueryWhenCategoryListIsEmpty() {
    // given
    when(categoryQueryService.getCategories(USER_ID)).thenReturn(new CategoryListResult(List.of()));

    // when
    CategoryListResult result = facade.getCategories(USER_ID);

    // then
    assertThat(result.categories()).isEmpty();
    verifyNoInteractions(categoryTodoCountPort);
  }

  @Test
  @DisplayName("카테고리 목록 조회 시 사용자 ID가 공백이면 INVALID_ACCESS_TOKEN으로 거부한다")
  void rejectsGetCategoriesForBlankUserId() {
    // when
    Throwable thrown = catchThrowable(() -> facade.getCategories("   "));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(AuthErrorCode.INVALID_ACCESS_TOKEN));

    verifyNoInteractions(categoryQueryService);
  }

  @Test
  @DisplayName("유효한 사용자 ID와 수정 요청이면 카테고리 수정 서비스를 호출한다")
  void updatesCategory() {
    // given
    UpdateCategoryCommand command = new UpdateCategoryCommand(USER_ID, CATEGORY_ID, "교양");

    // when
    facade.updateCategory(command);

    // then
    verify(categoryCommandService).updateCategory(USER_ID, CATEGORY_ID, "교양");
  }

  @Test
  @DisplayName("카테고리 수정 시 사용자 ID가 공백이면 INVALID_ACCESS_TOKEN으로 거부한다")
  void rejectsUpdateCategoryForBlankUserId() {
    // given
    UpdateCategoryCommand command = new UpdateCategoryCommand("   ", CATEGORY_ID, "교양");

    // when
    Throwable thrown = catchThrowable(() -> facade.updateCategory(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(AuthErrorCode.INVALID_ACCESS_TOKEN));

    verifyNoInteractions(categoryCommandService);
  }

  @Test
  @DisplayName("유효한 사용자 ID와 카테고리 ID이면 카테고리 삭제 서비스를 호출한다")
  void deletesCategory() {
    // when
    facade.deleteCategory(USER_ID, CATEGORY_ID);

    // then
    verify(categoryCommandService).deleteCategory(USER_ID, CATEGORY_ID);
  }

  @Test
  @DisplayName("카테고리 삭제 시 사용자 ID가 공백이면 INVALID_ACCESS_TOKEN으로 거부한다")
  void rejectsDeleteCategoryForBlankUserId() {
    // when
    Throwable thrown = catchThrowable(() -> facade.deleteCategory("   ", CATEGORY_ID));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(AuthErrorCode.INVALID_ACCESS_TOKEN));

    verifyNoInteractions(categoryCommandService);
  }

  @Test
  @DisplayName("탈퇴 회원의 카테고리 생성은 DB 변경 전에 거부한다")
  void rejectsWithdrawnUserWrite() {
    // given
    CategoryFacade guarded =
        new CategoryFacade(
            categoryCommandService, categoryQueryService, categoryTodoCountPort, userId -> false);
    CreateCategoryCommand command = new CreateCategoryCommand(USER_ID, "전공");

    // when
    Throwable thrown = catchThrowable(() -> guarded.createCategory(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(AuthErrorCode.INVALID_ACCESS_TOKEN));
    verifyNoInteractions(categoryCommandService);
  }
}
