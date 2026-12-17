package com.tomo.todo.service.model;

/**
 * 활성 집중 세션에 표시할 To-do 요약 정보.
 *
 * @param todoId To-do ID
 * @param title To-do 제목
 * @param categoryName 공부 카테고리 이름 (미지정·삭제 시 null)
 * @param deleted 소프트 삭제 여부
 */
public record TodoFocusSummary(Long todoId, String title, String categoryName, boolean deleted) {}
