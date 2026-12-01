package com.tomo.focus.repository;

import com.tomo.focus.entity.FocusRound;
import org.springframework.data.jpa.repository.JpaRepository;

/** 집중 세션 회차 저장과 조회를 제공한다. */
public interface FocusRoundRepository extends JpaRepository<FocusRound, Long> {}
