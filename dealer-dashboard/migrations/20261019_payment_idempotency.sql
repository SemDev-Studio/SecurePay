-- Issue #12: duplicate payments.
-- Exactly-once crediting. applyPayment() writes an idempotency_key on every
-- payment (the Paystack reference, or a client key for manual payments) and
-- inserts only when no row holds that key. The runtime guard in
-- src/lib/payment-integrity.ts applies the same changes on first use, so this
-- file is safe to run before or after a deploy.

ALTER TABLE payments ADD COLUMN idempotency_key TEXT;

CREATE UNIQUE INDEX IF NOT EXISTS idx_payments_idempotency_key
  ON payments(idempotency_key) WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_payments_reference ON payments(reference);

CREATE TABLE IF NOT EXISTS payment_voids (
  id                 TEXT PRIMARY KEY,
  payment_id         TEXT NOT NULL,
  account_id         TEXT NOT NULL,
  amount             INTEGER NOT NULL,
  method             TEXT,
  reference          TEXT,
  recorded_by        TEXT,
  payment_created_at INTEGER,
  kept_payment_id    TEXT,
  balance_reduced    INTEGER NOT NULL DEFAULT 0,
  reason             TEXT,
  voided_by          TEXT NOT NULL,
  voided_at          INTEGER NOT NULL DEFAULT (unixepoch())
);
CREATE INDEX IF NOT EXISTS idx_payment_voids_account ON payment_voids(account_id, voided_at DESC);

-- Key the oldest row of each Paystack reference. Later duplicates stay unkeyed
-- until an admin voids them from Finance → Duplicate Payments, which corrects
-- each customer's balance and due date.
UPDATE payments
   SET idempotency_key = reference
 WHERE idempotency_key IS NULL
   AND reference LIKE 'paystack:%'
   AND id = (SELECT p2.id FROM payments p2 WHERE p2.reference = payments.reference ORDER BY p2.created_at, p2.id LIMIT 1);
