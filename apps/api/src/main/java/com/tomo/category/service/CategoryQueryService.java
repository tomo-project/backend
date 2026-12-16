package com.tomo.category.service;

import com.tomo.category.repository.CategoryRepository;
import com.tomo.category.service.model.CategoryItemResult;
import com.tomo.category.service.model.CategoryListResult;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 공부 카테고리를 조회한다. */
@Service
public class CategoryQueryService implements CategoryTodoQueryService {
  private final CategoryRepository categoryRepository;
  private final CategoryTodoCountPort categoryTodoCountPort;

  /**
   * 카테고리 저장소와 카테고리별 To-do 개수 조회 포트를 주입받는다.
   *
   * @param categoryRepository 카테고리 저장소
   * @param categoryTodoCountPort 카테고리별 미삭제 To-do 개수 조회 포트
   */
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "Spring이 관리하는 JPA Repository와 포트 빈을 공유 의존성으로 주입받는다.")
  public CategoryQueryService(
      CategoryRepository categoryRepository, CategoryTodoCountPort categoryTodoCountPort) {
    this.categoryRepository = categoryRepository;
    this.categoryTodoCountPort = categoryTodoCountPort;
  }

  /**
   * 사용자의 공부 카테고리 목록과 각 카테고리에 속한 미삭제 To-do 개수를 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @return 사용자의 공부 카테고리 목록 조회 결과
   */
  @Transactional(readOnly = true)
  public CategoryListResult getCategories(String userId) {
    List<CategoryItemResult> categories =
        categoryRepository.findAllItemsByUserIdOrderByIdAsc(userId);
    if (categories.isEmpty()) {
      return new CategoryListResult(List.of());
    }
    Map<String, Long> todoCountByCategoryName =
        categoryTodoCountPort.countActiveTodosByCategoryName(userId);
    List<CategoryItemResult> enriched =
        categories.stream()
            .map(
                item ->
                    new CategoryItemResult(
                        item.categoryId(),
                        item.name(),
                        todoCountByCategoryName.getOrDefault(item.name(), 0L)))
            .toList();
    return new CategoryListResult(enriched);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean existsUserCategory(String userId, String categoryName) {
    if (userId == null || userId.isBlank() || categoryName == null || categoryName.isBlank()) {
      return false;
    }
    return categoryRepository.existsByUserIdAndCategoryName(userId, categoryName);
  }
}
