package com.tomo.focus.repository;

/** 집중 세션에 연결된 회고 요약(ID·한 줄 회고) 조회 프로젝션. */
public interface FocusReflectionNoteProjection {
  /**
   * 집중 회고 ID를 반환한다.
   *
   * @return 집중 회고 ID
   */
  Long getRecordId();

  /**
   * 집중 세션 ID를 반환한다.
   *
   * @return 집중 세션 ID
   */
  String getSessionId();

  /**
   * 회고 한 줄 내용을 반환한다.
   *
   * @return 회고 내용 (미작성 시 null)
   */
  String getNote();
}
