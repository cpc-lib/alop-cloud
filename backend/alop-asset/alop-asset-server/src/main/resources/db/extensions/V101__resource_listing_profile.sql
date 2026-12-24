-- Extension DDL outside frozen spec/alop-v7.0/ for C-end rental listing search attributes:
-- city_code/city_name (city filter), monthly_rent (price range), orientation (facing direction),
-- distance_meters & landmark (proximity), district_name, geo coordinates (longitude/latitude),
-- highlights, listing_status (PUBLISHED/OFFLINE tombstone), and monotonic data_version for ES external_gte.
CREATE TABLE IF NOT EXISTS resource_listing_profile (
  resource_unit_id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  city_code VARCHAR(32) NULL,
  city_name VARCHAR(64) NULL,
  monthly_rent DECIMAL(12,2) NULL,
  orientation VARCHAR(32) NULL,
  distance_meters INT NULL,
  nearby_landmark VARCHAR(128) NULL,
  district_name VARCHAR(128) NULL,
  longitude DECIMAL(10,7) NULL,
  latitude DECIMAL(10,7) NULL,
  highlights VARCHAR(512) NULL,
  listing_status VARCHAR(32) NOT NULL DEFAULT 'PUBLISHED',
  data_version BIGINT NOT NULL DEFAULT 1,
  updated_at DATETIME(3) NOT NULL,
  KEY idx_listing_profile_search (tenant_id, monthly_rent, orientation, distance_meters),
  KEY idx_listing_profile_city (tenant_id, city_code, city_name),
  KEY idx_listing_profile_status (tenant_id, listing_status, data_version)
);
