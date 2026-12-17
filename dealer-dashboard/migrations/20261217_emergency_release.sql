CREATE TABLE IF NOT EXISTS emergency_release_grants (
  id TEXT PRIMARY KEY NOT NULL,
  account_id TEXT NOT NULL DEFAULT '',
  imei TEXT NOT NULL,
  device_id TEXT,
  device_hmac_secret TEXT,
  fcm_token TEXT,
  reason TEXT NOT NULL DEFAULT '',
  created_by TEXT,
  created_by_name TEXT,
  created_at INTEGER NOT NULL,
  consumed_at INTEGER,
  expires_at INTEGER
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_emergency_release_grants_active_imei
  ON emergency_release_grants(imei) WHERE consumed_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_emergency_release_grants_lookup
  ON emergency_release_grants(imei, account_id, consumed_at, expires_at);
