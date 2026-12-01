package com.tomo.focus.repository;

import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;

/** 집중 세션 저장과 조회를 제공한다. */
public interface FocusSessionRepository extends JpaRepository<FocusSession, String> {
  /**
   * 사용자의 활성 집중 세션이 있는지 확인한다.
   *
   * @param userId 사용자 식별자
   * @param statuses 활성 상태 목록
   * @return 활성 집중 세션 존재 여부
   */
  boolean existsByUserIdAndStatusIn(String userId, Collection<FocusSessionStatus> statuses);
}
