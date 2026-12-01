package com.tomo.focus.service;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.exception.FocusErrorCode;
import com.tomo.focus.repository.FocusSessionRepository;
import com.tomo.focus.service.command.StartFocusSessionCommand;
import com.tomo.focus.service.model.FocusSessionResult;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 집중 세션 생성 업무를 수행한다. */
@Service
public class FocusCommandService {
  private static final Logger LOG = LoggerFactory.getLogger(FocusCommandService.class);
  private static final List<FocusSessionStatus> ACTIVE_STATUSES =
      List.of(FocusSessionStatus.FOCUSING, FocusSessionStatus.RESTING, FocusSessionStatus.PAUSED);
  private static final int MAX_MINUTES = Integer.MAX_VALUE / 60;

  private final FocusSessionRepository focusSessionRepository;

  /**
   * 집중 세션 저장소를 주입받는다.
   *
   * @param focusSessionRepository 집중 세션 저장소
   */
  public FocusCommandService(FocusSessionRepository focusSessionRepository) {
    this.focusSessionRepository = focusSessionRepository;
  }

  /**
   * 인증된 사용자의 집중 세션을 시작한다.
   *
   * @param command 집중 세션 시작 입력 값
   * @return 생성된 집중 세션의 문자열 기본 키
   * @throws BusinessException 요청 값이 유효하지 않거나 활성 집중 세션이 이미 있는 경우
   */
  public FocusSessionResult startSession(StartFocusSessionCommand command) {
    validateStartCommand(command);
    if (focusSessionRepository.existsByUserIdAndStatusIn(command.userId(), ACTIVE_STATUSES)) {
      LOG.debug("집중 세션 생성 거부. 사용자에게 활성 세션이 이미 존재함");
      throw new BusinessException(FocusErrorCode.FOCUS_SESSION_ALREADY_ACTIVE);
    }

    String sessionId = "session_" + UUID.randomUUID().toString().replace("-", "");
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    FocusSession session =
        new FocusSession(
            sessionId,
            command.userId(),
            command.todoId(),
            command.repeatCount(),
            Math.multiplyExact(command.focusMinutes(), 60),
            Math.multiplyExact(command.breakMinutes(), 60),
            now);
    FocusSession saved = focusSessionRepository.saveAndFlush(session);
    return new FocusSessionResult(saved.getId());
  }

  /**
   * 집중 세션 시작 요청 값을 검증한다.
   *
   * @param command 검증할 입력 값
   * @throws BusinessException 사용자 ID 또는 분 단위 설정값이 유효하지 않은 경우
   */
  public static void validateStartCommand(StartFocusSessionCommand command) {
    if (command == null
        || command.userId() == null
        || command.userId().isBlank()
        || command.focusMinutes() == null
        || command.focusMinutes() <= 0
        || command.focusMinutes() > MAX_MINUTES
        || command.breakMinutes() == null
        || command.breakMinutes() < 0
        || command.breakMinutes() > MAX_MINUTES
        || command.repeatCount() == null
        || command.repeatCount() <= 0
        || (command.todoId() != null && command.todoId() <= 0)) {
      LOG.debug("집중 세션 시작 요청 유효성 검증 실패");
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
  }
}
