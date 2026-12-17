CREATE UNIQUE INDEX IF NOT EXISTS idx_down_payment_pending_one
  ON down_payment_submissions(account_id) WHERE status = 'pending';
