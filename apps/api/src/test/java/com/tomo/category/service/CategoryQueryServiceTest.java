package com.tomo.category.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tomo.category.repository.CategoryRepository;
import com.tomo.category.service.model.CategoryItemResult;
import com.tomo.category.service.model.CategoryListResult;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CategoryQueryServiceTest {
  private static final String USER_ID = "user-id";

  @Mock private CategoryRepository categoryRepository;
  @Mock private CategoryTodoCountPort categoryTodoCountPort;

  private CategoryQueryService service;

  @BeforeEach
  void setUp() {
    service = new CategoryQueryService(categoryRepository, categoryTodoCountPort);
  }

  @Test
  @DisplayName("사용자의 카테고리 목록을 ID 오름차순으로 조회하고 카테고리별 미삭제 To-do 개수를 결합해 반환한다")
  void returnsUserCategories() {
    // given
    List<CategoryItemResult> items =
        List.of(new CategoryItemResult(1L, "전공"), new CategoryItemResult(2L, "교양"));
    when(categoryRepository.findAllItemsByUserIdOrderByIdAsc(USER_ID)).thenReturn(items);
    when(categoryTodoCountPort.countActiveTodosByCategoryName(USER_ID))
        .thenReturn(Map.of("전공", 4L));

    // when
    CategoryListResult result = service.getCategories(USER_ID);

    // then
    assertThat(result.categories())
        .containsExactly(
            new CategoryItemResult(1L, "전공", 4L), new CategoryItemResult(2L, "교양", 0L));
    verify(categoryRepository).findAllItemsByUserIdOrderByIdAsc(USER_ID);
    verify(categoryTodoCountPort).countActiveTodosByCategoryName(USER_ID);
  }

  @Test
  @DisplayName("등록된 카테고리가 없으면 To-do 개수 집계를 호출하지 않고 빈 목록을 반환한다")
  void skipsTodoCountQueryWhenCategoryListIsEmpty() {
    // given
    when(categoryRepository.findAllItemsByUserIdOrderByIdAsc(USER_ID)).thenReturn(List.of());

    // when
    CategoryListResult result = service.getCategories(USER_ID);

    // then
    assertThat(result.categories()).isEmpty();
    verifyNoInteractions(categoryTodoCountPort);
  }

  @Test
  @DisplayName("사용자에게 지정한 이름의 카테고리가 존재하면 true를 반환한다")
  void returnsTrueWhenUserCategoryExists() {
    // given
    when(categoryRepository.existsByUserIdAndCategoryName(USER_ID, "전공")).thenReturn(true);

    // when
    boolean exists = service.existsUserCategory(USER_ID, "전공");

    // then
    assertThat(exists).isTrue();
  }

  @Test
  @DisplayName("사용자 ID 또는 카테고리 이름이 비어 있으면 저장소 조회 없이 false를 반환한다")
  void returnsFalseWhenUserIdOrCategoryNameIsBlank() {
    // when
    boolean nullUser = service.existsUserCategory(null, "전공");
    boolean blankCategory = service.existsUserCategory(USER_ID, "   ");

    // then
    assertThat(nullUser).isFalse();
    assertThat(blankCategory).isFalse();
    verifyNoInteractions(categoryRepository);
  }
}
