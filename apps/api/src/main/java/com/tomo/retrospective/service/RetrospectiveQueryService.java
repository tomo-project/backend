package com.tomo.retrospective.service;

import com.tomo.common.exception.BusinessException;
import com.tomo.retrospective.entity.FocusDistractionCode;
import com.tomo.retrospective.entity.FocusReflection;
import com.tomo.retrospective.entity.ReflectionDistraction;
import com.tomo.retrospective.exception.FocusRecordErrorCode;
import com.tomo.retrospective.repository.FocusReflectionRepository;
import com.tomo.retrospective.repository.ReflectionDistractionRepository;
import com.tomo.retrospective.service.model.FocusReflectionDetailResult;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 집중 회고 조회 업무를 수행한다. */
@Service
public class RetrospectiveQueryService {
  private final FocusReflectionRepository focusReflectionRepository;
  private final ReflectionDistractionRepository reflectionDistractionRepository;

  /**
   * 집중 회고·방해요소 저장소를 주입받는다.
   *
   * @param focusReflectionRepository 집중 회고 저장소
   * @param reflectionDistractionRepository 집중 회고 방해요소 저장소
   */
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "Spring이 관리하는 저장소 빈을 공유 의존성으로 주입받는다.")
  public RetrospectiveQueryService(
      FocusReflectionRepository focusReflectionRepository,
      ReflectionDistractionRepository reflectionDistractionRepository) {
    this.focusReflectionRepository = focusReflectionRepository;
    this.reflectionDistractionRepository = reflectionDistractionRepository;
  }

  /**
   * 집중 회고 상세 정보를 조회한다.
   *
   * @param recordId 조회할 집중 회고 ID
   * @return 집중 회고 상세 조회 결과
   * @throws BusinessException recordId가 유효하지 않거나 집중 회고가 존재하지 않는 경우
   */
  @Transactional(readOnly = true)
  public FocusReflectionDetailResult getReflectionDetail(Long recordId) {
    validateRecordId(recordId);

    FocusReflection reflection =
        focusReflectionRepository
            .findById(recordId)
            .orElseThrow(() -> new BusinessException(FocusRecordErrorCode.FOCUS_RECORD_NOT_FOUND));
    List<FocusDistractionCode> distractions =
        reflectionDistractionRepository.findAllByFocusReflectionId(recordId).stream()
            .map(ReflectionDistraction::getDistractionCode)
            .sorted(Comparator.naturalOrder())
            .toList();

    return new FocusReflectionDetailResult(
        reflection.getSessionId(),
        reflection.getFocusScore(),
        distractions,
        reflection.getOtherDistraction(),
        reflection.getNote());
  }

  /**
   * 상세 조회용 recordId가 1 이상의 양수인지 검증한다.
   *
   * @param recordId 검증할 집중 회고 ID
   * @throws BusinessException recordId가 null이거나 1 미만인 경우
   */
  public static void validateRecordId(Long recordId) {
    if (recordId == null || recordId <= 0L) {
      throw new BusinessException(FocusRecordErrorCode.INVALID_RECORD_ID);
    }
  }
}
