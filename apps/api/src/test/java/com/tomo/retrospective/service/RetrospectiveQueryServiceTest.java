package com.tomo.retrospective.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tomo.common.exception.BusinessException;
import com.tomo.retrospective.entity.FocusDistractionCode;
import com.tomo.retrospective.entity.FocusReflection;
import com.tomo.retrospective.entity.ReflectionDistraction;
import com.tomo.retrospective.exception.FocusRecordErrorCode;
import com.tomo.retrospective.repository.FocusReflectionRepository;
import com.tomo.retrospective.repository.ReflectionDistractionRepository;
import com.tomo.retrospective.service.model.FocusReflectionDetailResult;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RetrospectiveQueryServiceTest {
  private static final Long RECORD_ID = 1L;
  private static final String SESSION_ID = "session_01J9ABCDEF";

  @Mock private FocusReflectionRepository focusReflectionRepository;
  @Mock private ReflectionDistractionRepository reflectionDistractionRepository;

  private RetrospectiveQueryService service;

  @BeforeEach
  void setUp() {
    service =
        new RetrospectiveQueryService(focusReflectionRepository, reflectionDistractionRepository);
  }

  @Test
  @DisplayName("집중 회고 상세 조회 시 회고 정보와 정렬된 방해요소 목록을 반환한다")
  void returnsReflectionDetailWithSortedDistractions() {
    // given
    FocusReflection reflection =
        new FocusReflection(
            SESSION_ID, 4, "택배 도착", "계획한 내용을 대부분 완료했다.", LocalDateTime.of(2026, 10, 6, 1, 0, 0));
    when(focusReflectionRepository.findById(RECORD_ID)).thenReturn(Optional.of(reflection));
    when(reflectionDistractionRepository.findAllByFocusReflectionId(RECORD_ID))
        .thenReturn(
            List.of(
                new ReflectionDistraction(RECORD_ID, FocusDistractionCode.FATIGUE),
                new ReflectionDistraction(RECORD_ID, FocusDistractionCode.SMARTPHONE_SNS)));

    // when
    FocusReflectionDetailResult result = service.getReflectionDetail(RECORD_ID);

    // then
    assertThat(result.sessionId()).isEqualTo(SESSION_ID);
    assertThat(result.focusScore()).isEqualTo(4);
    assertThat(result.distractions())
        .containsExactly(FocusDistractionCode.SMARTPHONE_SNS, FocusDistractionCode.FATIGUE);
    assertThat(result.otherDistraction()).isEqualTo("택배 도착");
    assertThat(result.note()).isEqualTo("계획한 내용을 대부분 완료했다.");
  }

  @Test
  @DisplayName("선택한 방해요소와 선택 텍스트가 없으면 빈 방해요소 목록과 null 텍스트를 반환한다")
  void returnsEmptyDistractionsAndNullOptionalFieldsWhenAbsent() {
    // given
    FocusReflection reflection =
        new FocusReflection(SESSION_ID, 5, null, null, LocalDateTime.of(2026, 10, 6, 1, 0, 0));
    when(focusReflectionRepository.findById(RECORD_ID)).thenReturn(Optional.of(reflection));
    when(reflectionDistractionRepository.findAllByFocusReflectionId(RECORD_ID))
        .thenReturn(List.of());

    // when
    FocusReflectionDetailResult result = service.getReflectionDetail(RECORD_ID);

    // then
    assertThat(result.sessionId()).isEqualTo(SESSION_ID);
    assertThat(result.focusScore()).isEqualTo(5);
    assertThat(result.distractions()).isEmpty();
    assertThat(result.otherDistraction()).isNull();
    assertThat(result.note()).isNull();
  }

  @Test
  @DisplayName("집중 회고가 존재하지 않으면 FOCUS_RECORD_NOT_FOUND 예외를 던진다")
  void throwsNotFoundWhenReflectionMissing() {
    // given
    when(focusReflectionRepository.findById(RECORD_ID)).thenReturn(Optional.empty());

    // when
    Throwable thrown = catchThrowable(() -> service.getReflectionDetail(RECORD_ID));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusRecordErrorCode.FOCUS_RECORD_NOT_FOUND));
    verifyNoInteractions(reflectionDistractionRepository);
  }

  @Test
  @DisplayName("recordId가 null이거나 1 미만이면 INVALID_RECORD_ID 예외를 던진다")
  void rejectsInvalidRecordId() {
    // given
    Long zeroId = 0L;
    Long negativeId = -1L;

    // when
    Throwable nullThrown = catchThrowable(() -> service.getReflectionDetail(null));
    Throwable zeroThrown = catchThrowable(() -> service.getReflectionDetail(zeroId));
    Throwable negativeThrown = catchThrowable(() -> service.getReflectionDetail(negativeId));

    // then
    for (Throwable thrown : List.of(nullThrown, zeroThrown, negativeThrown)) {
      assertThat(thrown)
          .isInstanceOfSatisfying(
              BusinessException.class,
              exception ->
                  assertThat(exception.getErrorCode())
                      .isEqualTo(FocusRecordErrorCode.INVALID_RECORD_ID));
    }
    verifyNoInteractions(focusReflectionRepository, reflectionDistractionRepository);
  }
}
