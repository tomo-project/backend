package com.tomo.retrospective.repository;

import com.tomo.retrospective.entity.FocusReflection;
import org.springframework.data.jpa.repository.JpaRepository;

/** 집중 회고 저장소. */
public interface FocusReflectionRepository extends JpaRepository<FocusReflection, Long> {
  /**
   * 지정한 집중 세션에 이미 회고가 존재하는지 확인한다.
   *
   * @param sessionId 집중 세션 ID
   * @return 회고가 존재하면 true
   */
  boolean existsBySessionId(String sessionId);
}
