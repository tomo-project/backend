package com.tomo.focus.repository;

import com.tomo.focus.entity.FocusInterval;
import org.springframework.data.jpa.repository.JpaRepository;

/** 집중 세션 시간 구간 저장과 조회를 제공한다. */
public interface FocusIntervalRepository extends JpaRepository<FocusInterval, Long> {}
