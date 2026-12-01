ALTER TABLE focus_sessions
    ADD COLUMN last_seen_at DATETIME(6) NULL COMMENT '마지막 정상 접속 확인 시각' AFTER users_id,
    ADD COLUMN event_version BIGINT NOT NULL DEFAULT 0 COMMENT '이벤트 버전' AFTER last_seen_at;

UPDATE focus_sessions
SET last_seen_at = started_at
WHERE last_seen_at IS NULL;

ALTER TABLE focus_sessions
    MODIFY COLUMN last_seen_at DATETIME(6) NOT NULL COMMENT '마지막 정상 접속 확인 시각',
    ADD CONSTRAINT chk_focus_sessions_event_version CHECK (event_version >= 0),
    ADD INDEX idx_focus_sessions_status_last_seen_at (status, last_seen_at);

CREATE TABLE focus_session_outbox (
    outbox_id BIGINT NOT NULL AUTO_INCREMENT COMMENT 'Outbox 아이디',
    session_id VARCHAR(43) NOT NULL COMMENT '집중 세션 아이디',
    event_type ENUM('SYNC_SESSION', 'DELETE_SESSION') NOT NULL COMMENT '이벤트 종류',
    event_version BIGINT NOT NULL COMMENT '이벤트 버전',
    payload JSON NOT NULL COMMENT '이벤트 데이터',
    status ENUM('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED') NOT NULL DEFAULT 'PENDING' COMMENT '처리 상태',
    retry_count INT NOT NULL DEFAULT 0 COMMENT '재시도 횟수',
    next_retry_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '다음 재시도 시각',
    claim_token VARCHAR(36) NULL DEFAULT NULL COMMENT '작업 선점 토큰',
    lease_until DATETIME(6) NULL DEFAULT NULL COMMENT '작업 선점 만료 시각',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '생성 일시',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '수정 일시',
    processed_at DATETIME(6) NULL DEFAULT NULL COMMENT '처리 완료 시각',
    last_error TEXT NULL COMMENT '마지막 오류',
    PRIMARY KEY (outbox_id),
    CONSTRAINT uq_focus_session_outbox_version UNIQUE (session_id, event_version),
    CONSTRAINT chk_outbox_event_version CHECK (event_version >= 0),
    CONSTRAINT chk_outbox_retry_count CHECK (retry_count >= 0),
    INDEX idx_outbox_pending (status, next_retry_at, outbox_id),
    INDEX idx_outbox_lease (status, lease_until, outbox_id),
    INDEX idx_outbox_processed (status, processed_at)
) ENGINE=InnoDB COMMENT='집중 세션 Transactional Outbox';
