-- Phase 1 + Phase 2 listing & resource media architecture (zero changes to frozen spec/alop-v7.0/).
-- Separates private asset/resource media library (resource_media) from channel-scoped listing snapshots (listing_media),
-- while denormalizing cover_file_id / cover_url / gallery_json on resource_listing_profile for fast catalog & ES sync.

ALTER TABLE resource_listing_profile
  ADD COLUMN cover_file_id BIGINT NULL,
  ADD COLUMN cover_url VARCHAR(512) NULL,
  ADD COLUMN gallery_json TEXT NULL;

CREATE TABLE IF NOT EXISTS resource_media (
  id BIGINT NOT NULL PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  asset_id BIGINT NOT NULL,
  resource_unit_id BIGINT NOT NULL,
  file_id BIGINT NULL,
  media_type VARCHAR(32) NOT NULL DEFAULT 'IMAGE',
  room_tag VARCHAR(32) NOT NULL DEFAULT 'LIVING',
  public_url VARCHAR(512) NOT NULL,
  thumb_url VARCHAR(512) NULL,
  is_cover TINYINT(1) NOT NULL DEFAULT 0,
  sort_order INT NOT NULL DEFAULT 0,
  caption VARCHAR(255) NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  KEY idx_rm_tenant_res (tenant_id, resource_unit_id, status, sort_order),
  KEY idx_rm_tenant_asset (tenant_id, asset_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS listing_media (
  id BIGINT NOT NULL PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  listing_id BIGINT NOT NULL,
  resource_unit_id BIGINT NOT NULL,
  source_media_id BIGINT NULL,
  channel VARCHAR(32) NOT NULL DEFAULT 'MINIAPP',
  file_id BIGINT NULL,
  media_type VARCHAR(32) NOT NULL DEFAULT 'IMAGE',
  room_tag VARCHAR(32) NOT NULL DEFAULT 'LIVING',
  public_url VARCHAR(512) NOT NULL,
  thumb_url VARCHAR(512) NULL,
  is_cover TINYINT(1) NOT NULL DEFAULT 0,
  sort_order INT NOT NULL DEFAULT 0,
  caption VARCHAR(255) NULL,
  watermarked TINYINT(1) NOT NULL DEFAULT 0,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  KEY idx_lm_tenant_res_ch (tenant_id, resource_unit_id, channel, status, sort_order),
  KEY idx_lm_tenant_listing (tenant_id, listing_id, channel, status, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
