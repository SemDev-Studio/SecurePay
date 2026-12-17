import type { D1Database } from '@cloudflare/workers-types';
import { v4 as uuidv4 } from 'uuid';

export interface EmergencyReleaseGrantRow {
  id: string;
  account_id: string;
  imei: string;
  device_id: string | null;
  reason: string;
  created_by: string | null;
  created_by_name: string | null;
  created_at: number;
  consumed_at: number | null;
  expires_at: number | null;
}

export interface EmergencyReleaseGrantInput {
  imei: string;
  accountId?: string;
  deviceId?: string;
  reason?: string;
  createdBy?: string;
  createdByName?: string;
}

const ACTIVE_GRANT_TTL_SECONDS = 7 * 24 * 60 * 60;

export async function ensureEmergencyReleaseSchema(db: D1Database): Promise<void> {
  await db.prepare(`
    CREATE TABLE IF NOT EXISTS emergency_release_grants (
      id TEXT PRIMARY KEY NOT NULL,
      account_id TEXT NOT NULL DEFAULT '',
      imei TEXT NOT NULL,
      device_id TEXT,
      reason TEXT NOT NULL DEFAULT '',
      created_by TEXT,
      created_by_name TEXT,
      created_at INTEGER NOT NULL,
      consumed_at INTEGER,
      expires_at INTEGER
    )
  `).run();
  await db.prepare(`
    CREATE UNIQUE INDEX IF NOT EXISTS idx_emergency_release_grants_active_imei
      ON emergency_release_grants(imei) WHERE consumed_at IS NULL
  `).run();
  await db.prepare(`
    CREATE INDEX IF NOT EXISTS idx_emergency_release_grants_lookup
      ON emergency_release_grants(imei, account_id, consumed_at, expires_at)
  `).run();
}

export async function getActiveEmergencyGrant(
  db: D1Database,
  imei: string,
  accountId = ''
): Promise<EmergencyReleaseGrantRow | null> {
  await ensureEmergencyReleaseSchema(db);
  const nowSec = Math.floor(Date.now() / 1000);
  return await db.prepare(`
    SELECT * FROM emergency_release_grants
     WHERE imei = ?
       AND consumed_at IS NULL
       AND (expires_at IS NULL OR expires_at > ?)
       AND (? = '' OR account_id = '' OR account_id = ?)
     ORDER BY created_at DESC
     LIMIT 1
  `).bind(imei, nowSec, accountId, accountId).first<EmergencyReleaseGrantRow>();
}

export async function listActiveEmergencyGrants(db: D1Database): Promise<EmergencyReleaseGrantRow[]> {
  await ensureEmergencyReleaseSchema(db);
  const nowSec = Math.floor(Date.now() / 1000);
  const result = await db.prepare(`
    SELECT * FROM emergency_release_grants
     WHERE consumed_at IS NULL AND (expires_at IS NULL OR expires_at > ?)
     ORDER BY created_at DESC
  `).bind(nowSec).all<EmergencyReleaseGrantRow>();
  return result.results || [];
}

export async function createEmergencyReleaseGrant(
  db: D1Database,
  input: EmergencyReleaseGrantInput
): Promise<EmergencyReleaseGrantRow> {
  await ensureEmergencyReleaseSchema(db);
  const nowSec = Math.floor(Date.now() / 1000);
  const expiresAt = nowSec + ACTIVE_GRANT_TTL_SECONDS;
  const accountId = String(input.accountId ?? '').trim();
  const deviceId = String(input.deviceId ?? '').trim();
  const reason = String(input.reason ?? '').trim() || 'Administrator emergency release';
  const createdBy = String(input.createdBy ?? '').trim();
  const createdByName = String(input.createdByName ?? '').trim();
  const active = await getActiveEmergencyGrant(db, input.imei, '');

  if (active) {
    await db.prepare(`
      UPDATE emergency_release_grants
         SET account_id = CASE WHEN ? = '' THEN account_id ELSE ? END,
             device_id = COALESCE(NULLIF(?, ''), device_id),
             reason = ?,
             created_by = ?,
             created_by_name = ?,
             created_at = ?,
             expires_at = ?,
             consumed_at = NULL
       WHERE id = ?
    `).bind(
      accountId, accountId, deviceId, reason, createdBy, createdByName, nowSec, expiresAt, active.id
    ).run();
    return (await db.prepare('SELECT * FROM emergency_release_grants WHERE id = ?')
      .bind(active.id).first<EmergencyReleaseGrantRow>())!;
  }

  const grant: EmergencyReleaseGrantRow = {
    id: uuidv4(),
    account_id: accountId,
    imei: input.imei,
    device_id: deviceId || null,
    reason,
    created_by: createdBy || null,
    created_by_name: createdByName || null,
    created_at: nowSec,
    consumed_at: null,
    expires_at: expiresAt
  };
  await db.prepare(`
    INSERT INTO emergency_release_grants (
      id, account_id, imei, device_id, reason, created_by, created_by_name,
      created_at, consumed_at, expires_at
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)
  `).bind(
    grant.id, grant.account_id, grant.imei, grant.device_id, grant.reason,
    grant.created_by, grant.created_by_name, grant.created_at, grant.expires_at
  ).run();
  return grant;
}

export async function revokeEmergencyReleaseGrant(db: D1Database, imei: string): Promise<boolean> {
  await ensureEmergencyReleaseSchema(db);
  const result = await db.prepare(`
    UPDATE emergency_release_grants SET consumed_at = ?
     WHERE imei = ? AND consumed_at IS NULL
  `).bind(Math.floor(Date.now() / 1000), imei).run();
  return Number(result.meta.changes ?? 0) > 0;
}

export async function consumeEmergencyReleaseGrant(
  db: D1Database,
  imei: string,
  accountId = ''
): Promise<EmergencyReleaseGrantRow | null> {
  const grant = await getActiveEmergencyGrant(db, imei, accountId);
  if (!grant) return null;
  const result = await db.prepare(`
    UPDATE emergency_release_grants SET consumed_at = ?
     WHERE id = ? AND consumed_at IS NULL
  `).bind(Math.floor(Date.now() / 1000), grant.id).run();
  if (Number(result.meta.changes ?? 0) !== 1) return null;
  return grant;
}
