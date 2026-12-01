package com.tomo.user.service;

import com.tomo.common.auth.exception.AuthErrorCode;
import com.tomo.common.exception.BusinessException;
import com.tomo.user.entity.AccountStatus;
import com.tomo.user.entity.User;
import com.tomo.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 집중 세션 시작의 동시 요청을 사용자 행 잠금으로 직렬화한다. */
@Service
public class UserFocusSessionLockServiceImpl implements UserFocusSessionLockService {
  private final UserRepository userRepository;

  /**
   * 사용자 저장소를 주입받는다.
   *
   * @param userRepository 사용자 저장소
   */
  public UserFocusSessionLockServiceImpl(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  @Override
  @Transactional
  public boolean lockUser(String userId) {
    User user =
        userRepository
            .findByIdForUpdate(userId)
            .orElseThrow(() -> new BusinessException(AuthErrorCode.INVALID_ACCESS_TOKEN));
    return user.getAccountStatus() == AccountStatus.ACTIVE;
  }
}
