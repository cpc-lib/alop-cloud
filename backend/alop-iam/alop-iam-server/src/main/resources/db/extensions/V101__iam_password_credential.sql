-- Extension DDL outside frozen spec/alop-v7.0/ for password history reuse prevention and expiry (ISSUE-019).
CREATE TABLE IF NOT EXISTS user_password_history (
  id BIGINT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  created_at DATETIME(3) NOT NULL,
  KEY idx_pwd_hist_user (user_id, created_at)
);

CREATE TABLE IF NOT EXISTS user_credential_state (
  user_id BIGINT PRIMARY KEY,
  password_changed_at DATETIME(3) NOT NULL,
  must_change TINYINT NOT NULL DEFAULT 0,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL
);
