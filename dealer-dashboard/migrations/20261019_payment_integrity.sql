-- Deploy before the application. Preserve historical ledger/balances for audit.
-- All reference-bearing payments acquire this receipt in their D1 transaction.
CREATE TABLE payment_receipts (
  reference TEXT PRIMARY KEY NOT NULL,
  payment_id TEXT NOT NULL REFERENCES payments(id) ON DELETE CASCADE,
  account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
  amount INTEGER NOT NULL CHECK (amount > 0)
);

-- Existing duplicates remain visible for reconciliation, but cannot be credited
-- again. Pick the earliest ledger row deterministically, never an arbitrary row.
INSERT INTO payment_receipts (reference, payment_id, account_id, amount)
SELECT trim(p.reference), p.id, p.account_id, p.amount
FROM payments p
WHERE trim(COALESCE(p.reference, '')) != ''
  AND p.id = (SELECT q.id FROM payments q WHERE trim(q.reference) = trim(p.reference)
              ORDER BY q.created_at, q.id LIMIT 1);

CREATE TABLE payment_application_guards (
  id TEXT PRIMARY KEY NOT NULL,
  valid INTEGER NOT NULL CONSTRAINT payment_snapshot_current CHECK (valid = 1)
);
CREATE INDEX IF NOT EXISTS idx_payments_reference ON payments(reference);
