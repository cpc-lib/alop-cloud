-- Extension DDL outside frozen spec/alop-v7.0/ for presale area tracking and ResourceSaleStatus backfill.
ALTER TABLE resource_unit
  ADD COLUMN estimated_area DECIMAL(12,2) NULL,
  ADD COLUMN measured_area DECIMAL(12,2) NULL;

UPDATE resource_unit
SET sale_status = CASE WHEN sellable = 1 THEN 'FOR_SALE' ELSE 'NOT_FOR_SALE' END
WHERE sale_status = 'ON_SHELF';
