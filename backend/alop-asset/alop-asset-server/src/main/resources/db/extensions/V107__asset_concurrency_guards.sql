-- Extension DDL: lock-free concurrency guards for alop-asset prelisting ordering & listing_media dedup.
-- 1. Adds monotonic prelist_version on resource_listing_profile so out-of-order published/closed
--    events across separate queues never resurrect a cleared prelisting badge (P1-21).
-- 2. Adds unique key uk_lm_source on listing_media to prevent duplicate source media rows per channel (P1-18).

ALTER TABLE resource_listing_profile
  ADD COLUMN prelist_version BIGINT NOT NULL DEFAULT -1;

ALTER TABLE listing_media
  ADD UNIQUE KEY uk_lm_source (tenant_id, resource_unit_id, channel, source_media_id);
