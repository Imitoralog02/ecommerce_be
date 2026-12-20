ALTER TABLE account.users ADD CONSTRAINT users_role_check CHECK (role IN ('CUSTOMER','ADMIN'));
ALTER TABLE session.refresh_sessions ADD CONSTRAINT refresh_session_window_check CHECK (expires_at > created_at);
ALTER TABLE recovery.password_reset_challenges ADD CONSTRAINT reset_window_check CHECK (expires_at > issued_at);
ALTER TABLE recovery.password_reset_challenges ADD CONSTRAINT reset_max_attempts_check CHECK (attempts <= 5);
