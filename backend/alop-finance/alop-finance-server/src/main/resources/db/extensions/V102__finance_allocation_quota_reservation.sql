-- Atomic reservation counters & optimistic version on payment_allocation
-- Prevents TOCTOU over-invoicing, over-refunding, and allocation reversal while active reservations exist.
ALTER TABLE payment_allocation
  ADD COLUMN reserved_invoice_amount DECIMAL(18,2) NOT NULL DEFAULT 0.00 AFTER allocation_amount,
  ADD COLUMN reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0.00 AFTER reserved_invoice_amount,
  ADD COLUMN version INT NOT NULL DEFAULT 0 AFTER status;
