ALTER TABLE `users`
  ADD INDEX `idx_users_status_created` (`account_status`, `created_at`, `users_id`);

ALTER TABLE `login_sessions`
  ADD INDEX `idx_login_sessions_expires` (`expires_at`, `login_session_id`);
