package com.tomo.retrospective.repository;

import com.tomo.retrospective.entity.ReflectionDistraction;
import com.tomo.retrospective.entity.ReflectionDistractionId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** 집중 회고 방해요소 저장소. */
public interface ReflectionDistractionRepository
    extends JpaRepository<ReflectionDistraction, ReflectionDistractionId> {
  /**
   * 지정한 집중 회고의 방해요소 목록을 조회한다.
   *
   * @param focusReflectionId 집중 회고 ID
   * @return 방해요소 목록
   */
  List<ReflectionDistraction> findAllByFocusReflectionId(Long focusReflectionId);
}
