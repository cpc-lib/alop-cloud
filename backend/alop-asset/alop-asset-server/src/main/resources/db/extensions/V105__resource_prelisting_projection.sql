-- Extension DDL outside frozen spec/alop-v7.0/ for pre-listing projection onto public resource catalog.
ALTER TABLE resource_listing_profile
  ADD COLUMN prelisted TINYINT NOT NULL DEFAULT 0,
  ADD COLUMN prelisting_no VARCHAR(64) NULL,
  ADD COLUMN prelist_available_from DATE NULL,
  ADD COLUMN prelist_asking_rent DECIMAL(18,2) NULL,
  ADD COLUMN prelist_incumbent_can_bid TINYINT NOT NULL DEFAULT 0;
