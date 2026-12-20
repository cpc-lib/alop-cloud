-- Extension DDL outside frozen spec/alop-v7.0/ for persistent external OAuth bindings (WeChat / Alipay -> platform_user.id).
CREATE TABLE IF NOT EXISTS user_external_identity (
  id BIGINT PRIMARY KEY,
  provider VARCHAR(32) NOT NULL,
  app_id VARCHAR(128) NOT NULL,
  open_id VARCHAR(191) NOT NULL,
  union_id VARCHAR(191) NULL,
  user_id BIGINT NOT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_user_ext_identity (provider, app_id, open_id),
  KEY idx_user_ext_user (user_id, status)
);
