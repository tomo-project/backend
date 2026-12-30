CREATE TABLE firebase_installation_deletions (
    deletion_id BIGINT NOT NULL AUTO_INCREMENT COMMENT 'Firebase 설치 ID 파기 작업 아이디',
    fid VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'Firebase 설치 ID',
    status ENUM('PENDING', 'PROCESSING', 'COMPLETED') NOT NULL DEFAULT 'PENDING' COMMENT '파기 작업 상태',
    retry_count INT NOT NULL DEFAULT 0 COMMENT '재시도 횟수',
    next_retry_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '다음 재시도 시각',
    claim_token VARCHAR(36) NULL DEFAULT NULL COMMENT '작업 선점 토큰',
    lease_until DATETIME(6) NULL DEFAULT NULL COMMENT '작업 선점 만료 시각',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 시각',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '수정 시각',
    processed_at DATETIME(6) NULL COMMENT '완료 시각',
    last_error VARCHAR(100) NULL COMMENT '마지막 오류 종류',
    PRIMARY KEY (deletion_id),
    CONSTRAINT chk_firebase_installation_deletion_retry_count CHECK (retry_count >= 0),
    INDEX idx_firebase_installation_deletions_pending (status, next_retry_at, deletion_id),
    INDEX idx_firebase_installation_deletions_lease (status, lease_until, deletion_id),
    INDEX idx_firebase_installation_deletions_fid_status (fid, status)
) ENGINE=InnoDB COMMENT='Firebase 설치 ID 파기 Transactional Outbox';
