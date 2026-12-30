package com.tomo.user.service;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.user.entity.AccountStatus;
import com.tomo.user.entity.User;
import com.tomo.user.repository.LoginSessionRepository;
import com.tomo.user.repository.SocialIdentityRepository;
import com.tomo.user.repository.UserRepository;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 가입 미완료 계정과 만료된 로그인 세션의 개인정보를 정리한다. */
@Service
public class UserDataCleanupService {
  private static final Duration PENDING_RETENTION = Duration.ofHours(24);
  private final UserRepository userRepository;
  private final SocialIdentityRepository socialIdentityRepository;
  private final LoginSessionRepository loginSessionRepository;
  private final Clock clock;

  /**
   * 회원·소셜 계정·로그인 세션 저장소와 기준 시계를 주입받는다.
   *
   * @param userRepository 회원 저장소
   * @param socialIdentityRepository 소셜 식별 정보 저장소
   * @param loginSessionRepository 로그인 세션 저장소
   * @param clock UTC 기준 시계
   */
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "Spring Repository와 Clock을 공유 의존성으로 주입받는다.")
  public UserDataCleanupService(
      UserRepository userRepository,
      SocialIdentityRepository socialIdentityRepository,
      LoginSessionRepository loginSessionRepository,
      Clock clock) {
    this.userRepository = userRepository;
    this.socialIdentityRepository = socialIdentityRepository;
    this.loginSessionRepository = loginSessionRepository;
    this.clock = clock;
  }

  /**
   * 요청 시점에도 가입 대기 상태인 계정과 소셜 식별 정보를 즉시 삭제한다.
   *
   * @param userId Signup Token의 사용자 ID
   * @return 가입 대기 계정이 삭제되었으면 true
   * @throws IllegalArgumentException 사용자 ID가 비어 있는 경우
   * @throws BusinessException 삭제 중 동시 요청 충돌이 발생한 경우
   */
  @Transactional
  public boolean deletePendingAccount(String userId) {
    if (userId == null || userId.isBlank()) {
      throw new IllegalArgumentException("사용자 ID가 필요하다.");
    }

    User user = userRepository.findByIdForUpdate(userId).orElse(null);
    if (user == null || user.getAccountStatus() != AccountStatus.PENDING) {
      return false;
    }

    socialIdentityRepository.deleteAllByUserId(userId);
    if (userRepository.deletePendingUser(userId) != 1) {
      throw new BusinessException(CommonErrorCode.CONCURRENT_REQUEST_CONFLICT);
    }
    return true;
  }

  /**
   * 생성 후 24시간이 지난 가입 대기 계정과 관련 소셜 식별 정보를 배치 삭제한다.
   *
   * @param limit 최대 계정 수
   * @return 삭제한 계정 수
   * @throws IllegalArgumentException 배치 크기가 양수가 아닌 경우
   * @throws BusinessException 잠금 조회 후 삭제 대상이 변경된 경우
   */
  @Transactional
  public int deleteExpiredPendingBatch(int limit) {
    requirePositiveLimit(limit);
    LocalDateTime cutoff = now().minus(PENDING_RETENTION);
    List<User> expired =
        userRepository.findExpiredPendingUsersForUpdate(cutoff, PageRequest.of(0, limit));
    if (expired.isEmpty()) {
      return 0;
    }

    List<String> userIds = expired.stream().map(User::getId).toList();
    socialIdentityRepository.deleteAllByUserIdIn(userIds);
    int deleted = userRepository.deleteExpiredPendingUsers(userIds, cutoff);
    if (deleted != userIds.size()) {
      throw new BusinessException(CommonErrorCode.CONCURRENT_REQUEST_CONFLICT);
    }
    return deleted;
  }

  /**
   * 만료 시각에 도달한 로그인 세션을 배치 삭제한다.
   *
   * @param limit 최대 세션 수
   * @return 삭제한 세션 수
   * @throws IllegalArgumentException 배치 크기가 양수가 아닌 경우
   */
  @Transactional
  public int deleteExpiredLoginSessionsBatch(int limit) {
    requirePositiveLimit(limit);
    return loginSessionRepository.deleteExpiredBatch(now(), limit);
  }

  private LocalDateTime now() {
    return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
  }

  private static void requirePositiveLimit(int limit) {
    if (limit <= 0) {
      throw new IllegalArgumentException("정리 배치 크기는 양수여야 한다.");
    }
  }
}
