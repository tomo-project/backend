ALTER TABLE `focus_reflections`
  DROP FOREIGN KEY `FK_focus_sessions_TO_focus_reflections_1`;

ALTER TABLE `focus_rounds`
  DROP FOREIGN KEY `FK_focus_sessions_TO_focus_rounds_1`;

ALTER TABLE `focus_sessions`
  ADD COLUMN `public_session_id` VARCHAR(43) NULL COMMENT '집중 세션 아이디';

UPDATE `focus_sessions`
SET `public_session_id` = CONCAT('session_', REPLACE(UUID(), '-', ''))
WHERE `public_session_id` IS NULL;

ALTER TABLE `focus_reflections`
  MODIFY COLUMN `session_id` VARCHAR(43) NOT NULL;

ALTER TABLE `focus_rounds`
  MODIFY COLUMN `session_id` VARCHAR(43) NOT NULL;

UPDATE `focus_reflections` AS r
JOIN `focus_sessions` AS s ON r.`session_id` = s.`session_id`
SET r.`session_id` = s.`public_session_id`;

UPDATE `focus_rounds` AS r
JOIN `focus_sessions` AS s ON r.`session_id` = s.`session_id`
SET r.`session_id` = s.`public_session_id`;

ALTER TABLE `focus_sessions`
  DROP PRIMARY KEY,
  DROP INDEX `session_id`,
  CHANGE COLUMN `session_id` `legacy_session_id` BIGINT NOT NULL,
  CHANGE COLUMN `public_session_id` `session_id` VARCHAR(43) NOT NULL,
  ADD PRIMARY KEY (`session_id`);

ALTER TABLE `focus_sessions`
  DROP COLUMN `legacy_session_id`;

ALTER TABLE `focus_reflections`
  ADD CONSTRAINT `FK_focus_sessions_TO_focus_reflections_1`
    FOREIGN KEY (`session_id`) REFERENCES `focus_sessions` (`session_id`);

ALTER TABLE `focus_rounds`
  ADD CONSTRAINT `FK_focus_sessions_TO_focus_rounds_1`
    FOREIGN KEY (`session_id`) REFERENCES `focus_sessions` (`session_id`);

ALTER TABLE `category`
  RENAME COLUMN `category_nm` TO `name`;

ALTER TABLE `todos`
  RENAME COLUMN `category_nm` TO `name`;

ALTER TABLE `focus_sessions`
  MODIFY COLUMN `status` ENUM(
    'FOCUSING',
    'RESTING',
    'PAUSED',
    'AWAITING_EXTENSION',
    'COMPLETED',
    'STOPPED'
  ) NOT NULL DEFAULT 'FOCUSING' COMMENT '진행 상태';
