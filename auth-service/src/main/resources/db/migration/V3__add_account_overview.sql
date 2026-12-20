-- User-facing profile fields and session counts; excludes passwords/reset secrets.
CREATE VIEW account_overview AS
SELECT u.id, u.email, u.full_name, u.phone, u.role, u.created_at, u.updated_at,
       (SELECT count(*) FROM refresh_sessions s WHERE s.user_id = u.id) AS session_count,
       (SELECT count(*) FROM refresh_sessions s WHERE s.user_id = u.id
          AND s.revoked_at IS NULL AND s.consumed_at IS NULL AND s.expires_at > CURRENT_TIMESTAMP) AS active_session_count
FROM users u;
