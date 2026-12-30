-- Extension DDL: adds optimistic lock version column on IAM role table so concurrent
-- role/permission edits fail cleanly with 409 OPTIMISTIC_LOCK_CONFLICT instead of lost updates.

ALTER TABLE role
  ADD COLUMN version INT NOT NULL DEFAULT 0;
