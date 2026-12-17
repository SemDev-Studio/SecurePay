import type { D1Database } from '@cloudflare/workers-types';
import type { R2Bucket } from '@cloudflare/workers-types';
import type { Status } from '$lib/types';

const HOUR_MS = 60 * 60 * 1000;
const DAY_MS = 24 * HOUR_MS;

const RELEASE_HORIZON_MS = 10 * 365 * DAY_MS;

export function releaseHorizon(now = Date.now()): number {
  return now + RELEASE_HORIZON_MS;
}

export interface DeviceSecurityPolicyPayload {
  version: number;
  frpEnabled: boolean;
  frpAccountIds: string[];
  blockFactoryReset: boolean;
  blockSafeBoot: boolean;
  blockDeveloperOptions: boolean;
  blockUnknownSources: boolean;
  blockAccountModification: boolean;
}

export function parseFrpAccountIds(raw: unknown): string[] {
  if (Array.isArray(raw)) {
    return raw.map((value) => String(value).trim())
      .filter((value) => /^[0-9]{6,32}$/.test(value))
      .filter((value, index, values) => values.indexOf(value) === index);
  }
  const text = String(raw ?? '').trim();
  if (!text) return [];
  try {
    const parsed = JSON.parse(text) as unknown;
    if (Array.isArray(parsed)) return parseFrpAccountIds(parsed);
  } catch {
    // Accept comma/newline separated IDs as a convenient ops format.
  }
  return text.split(/[\s,]+/)
    .map((value) => value.trim())
    .filter((value) => /^[0-9]{6,32}$/.test(value))
    .filter((value, index, values) => values.indexOf(value) === index);
}

export async function getDealerSecurityPolicy(event: { platform?: App.Platform | null }, dealerId: string): Promise<DeviceSecurityPolicyPayload> {
  const db = getDb(event);
  const dealer = await db.prepare(`
    SELECT d.id, d.role, d.frp_account_ids, d.security_policy_updated_at,
           b.admin_id AS branch_admin_id, a.owner_id AS agency_owner_id
    FROM dealers d
    LEFT JOIN branches b ON b.id = d.branch_id
    LEFT JOIN agencies a ON a.id = d.agency_id
    WHERE d.id = ?
  `).bind(dealerId).first<{
    id: string;
    role: string;
    frp_account_ids?: string | null;
    security_policy_updated_at?: number | null;
    branch_admin_id?: string | null;
    agency_owner_id?: string | null;
  }>();

  const candidates = [
    dealer?.role === 'AGENT' ? dealer.branch_admin_id : null,
    dealer?.role === 'AGENT' || dealer?.role === 'BRANCH_ADMIN' ? dealer?.agency_owner_id : null,
    dealer?.id ?? dealerId
  ].filter((value, index, values): value is string => Boolean(value) && values.indexOf(value) === index);

  let selectedIds: string[] = [];
  let selectedUpdatedAt = 0;
  for (const candidateId of candidates) {
    const row = candidateId === dealer?.id
      ? dealer
      : await db.prepare('SELECT frp_account_ids, security_policy_updated_at FROM dealers WHERE id = ?')
          .bind(candidateId)
          .first<{ frp_account_ids?: string | null; security_policy_updated_at?: number | null }>();
    const ids = parseFrpAccountIds(row?.frp_account_ids);
    if (ids.length > 0) {
      selectedIds = ids;
      selectedUpdatedAt = Number(row?.security_policy_updated_at ?? 0);
      break;
    }
  }

  const fromEnv = parseFrpAccountIds(event.platform?.env?.FRP_ACCOUNT_IDS ?? '');
  const frpAccountIds = selectedIds.length > 0 ? selectedIds : fromEnv;
  const version = selectedUpdatedAt * 1000 || Date.now();
  return {
    version,
    frpEnabled: frpAccountIds.length > 0,
    frpAccountIds,
    blockFactoryReset: true,
    blockSafeBoot: true,
    blockDeveloperOptions: true,
    blockUnknownSources: true,
    blockAccountModification: true
  };
}

export function generateDeviceApiSecret(): string {
  return generateToken(32);
}

export function generateAccountId(): string {
  const bytes = new Uint8Array(6);
  crypto.getRandomValues(bytes);
  const hex = Array.from(bytes).map(b => b.toString(16).padStart(2, '0')).join('');
  return `ACC-${hex.toUpperCase()}`;
}


export function releaseApproved(row: Record<string, unknown>): boolean {
  return Number(row.release_approved ?? 0) === 1 || Number(row.amount_paid ?? 0) >= Number(row.total_loan_amount ?? 1);
}

export function releaseFields(row: Record<string, unknown>): {
  releaseApproved: boolean;
  releaseApprovedAt: number | null;
  releasedAt: number | null;
} {
  const approvedAt = row.release_approved_at == null ? null : Number(row.release_approved_at) * 1000;
  const releasedAt = row.released_at == null ? null : Number(row.released_at) * 1000;
  return {
    releaseApproved: releaseApproved(row),
    releaseApprovedAt: approvedAt,
    releasedAt
  };
}

const DEVICE_ADMIN_COMPONENT = 'com.touchbase.securepay.client/com.touchbase.user.admin.SecurePayDeviceAdminReceiver';

export interface ApkMeta {
  url: string;
  sha256Base64: string;
  signatureChecksumBase64?: string;
  versionName: string;
  versionCode: number;
  updatedAt: number;
}

export function computeStatus(nextPaymentDueEpochMillis: number, now = Date.now()): Status {
  if (now >= nextPaymentDueEpochMillis) return 'LOCKED';
  if (nextPaymentDueEpochMillis - now <= DAY_MS) return 'WARNING';
  return 'ACTIVE';
}

/**
 * Whether the required down payment has been settled for an account row.
 *
 * The first payments on an account accumulate toward the down payment, so an
 * account is considered settled once the money actually received (amount_paid)
 * covers the required down_payment — or once an admin explicitly confirmed the
 * agent-cash submission (down_payment_status = 'confirmed'). While unsettled,
 * the phone must remain locked regardless of next_payment_due.
 */
const UNSETTLED_DOWN_PAYMENT_STATUSES = new Set(['UNPAID', 'PENDING', 'REJECTED']);

export function downPaymentSettled(row: Record<string, unknown>): boolean {
  const required = Number(row.down_payment ?? 0) || 0;
  if (required <= 0) return true;
  const status = String(row.down_payment_status ?? '').trim().toUpperCase();
  if (status === 'CONFIRMED') return true;
  if (UNSETTLED_DOWN_PAYMENT_STATUSES.has(status)) return false;
  // Accounts whose status column predates the workflow: money already paid
  // toward the loan counts as settlement.
  return Number(row.amount_paid ?? 0) >= required;
}

/**
 * Canonical account status for a DB row, honoring (in priority order):
 * release approval, stolen flag, dealer force-lock, an unsettled down payment,
 * and finally the payment deadline. Callers replaced bespoke ternaries with this
 * so the down-payment lock is enforced consistently across dashboards + devices.
 */
export function computeAccountStatus(row: Record<string, unknown>, now = Date.now()): Status {
  if (releaseApproved(row)) return 'ACTIVE';
  if (Number(row.is_stolen ?? 0) === 1) return 'STOLEN';
  if (Number(row.locked_by_dealer ?? 0) === 1) return 'LOCKED';
  if (!downPaymentSettled(row)) return 'LOCKED';
  return computeStatus(Number(row.next_payment_due), now);
}

let ensureDownPaymentSchemaPromise: Promise<void> | null = null;

/**
 * Creates the down_payment_submissions table (and backfills the account columns
 * it needs) if it doesn't exist yet. Idempotent and shared by every code path
 * that writes down-payment state — payments, sync, webhooks and the
 * down-payments admin routes — so a payment batch never fails on a fresh
 * database that hasn't run the migration or opened the admin page yet.
 */
export function ensureDownPaymentSchema(db: D1Database): Promise<void> {
  if (!ensureDownPaymentSchemaPromise) {
    ensureDownPaymentSchemaPromise = (async () => {
      await db.prepare(`CREATE TABLE IF NOT EXISTS down_payment_submissions (
        id TEXT PRIMARY KEY, account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        device_id TEXT NOT NULL REFERENCES devices(id), agent_id TEXT NOT NULL REFERENCES dealers(id),
        amount INTEGER NOT NULL, status TEXT NOT NULL DEFAULT 'pending' CHECK(status IN ('pending','confirmed','rejected','cancelled')),
        method TEXT NOT NULL DEFAULT 'cash', reference TEXT, submitted_at INTEGER NOT NULL DEFAULT (unixepoch()),
        confirmed_by TEXT REFERENCES dealers(id), confirmed_at INTEGER, note TEXT,
        created_at INTEGER DEFAULT (unixepoch()), updated_at INTEGER DEFAULT (unixepoch())
      )`).run();
      await db.prepare(`CREATE UNIQUE INDEX IF NOT EXISTS idx_down_payment_pending_one
        ON down_payment_submissions(account_id) WHERE status = 'pending'`).run();
      const info = await db.prepare('PRAGMA table_info(accounts)').all();
      const cols = new Set(info.results.map((r: { name?: unknown }) => String(r.name)));
      for (const [c, ddl] of [['down_payment_status','TEXT'],['down_payment_confirmed_by','TEXT'],['down_payment_confirmed_at','INTEGER']] as const) {
        if (!cols.has(c)) await db.prepare(`ALTER TABLE accounts ADD COLUMN ${c} ${ddl}`).run();
      }
    })().catch((e) => { ensureDownPaymentSchemaPromise = null; throw e; });
  }
  return ensureDownPaymentSchemaPromise;
}

export function jsonResponse(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json' }
  });
}

export function errorResponse(message: string, status = 400): Response {
  return jsonResponse({ error: message }, status);
}

export function parseBody<T>(request: Request): Promise<T> {
  return request.json() as Promise<T>;
}

export function getDb(event: { platform?: App.Platform | null }): D1Database {
  if (!event.platform?.env?.DB) {
    throw new Error('D1 database not available');
  }
  return event.platform.env.DB;
}

export function getPaystackSecret(event: { platform?: App.Platform | null }): string {
  return event.platform?.env?.PAYSTACK_SECRET_KEY || (typeof process !== 'undefined' ? (process.env?.PAYSTACK_SECRET_KEY || '') : '') || '';
}

let mockR2Instance: any = null;

function createMockR2(): any {
  // Dynamic require for Node.js only — will throw in Workers (caught below)
  const fs = require('fs');
  const path = require('path');
  const baseDir = path.resolve('.kyc_local_storage');
  if (!fs.existsSync(baseDir)) {
    fs.mkdirSync(baseDir, { recursive: true });
  }
  return {
    async put(key: string, value: any, _options?: any) {
      const safeKey = key.replace(/[^a-zA-Z0-9_.-]/g, '_');
      const filePath = path.join(baseDir, safeKey);
      let buffer: Buffer;
      if (value instanceof Uint8Array) {
        buffer = Buffer.from(value.buffer, value.byteOffset, value.byteLength);
      } else if (value instanceof ArrayBuffer) {
        buffer = Buffer.from(value);
      } else if (typeof value === 'string') {
        buffer = Buffer.from(value, 'utf-8');
      } else {
        buffer = Buffer.from(value);
      }
      fs.writeFileSync(filePath, buffer);
      return {};
    },
    async get(key: string) {
      const safeKey = key.replace(/[^a-zA-Z0-9_.-]/g, '_');
      const filePath = path.join(baseDir, safeKey);
      if (!fs.existsSync(filePath)) {
        return null;
      }
      const data = fs.readFileSync(filePath);
      return {
        arrayBuffer: async () => {
          const ab = new ArrayBuffer(data.length);
          const view = new Uint8Array(ab);
          for (let i = 0; i < data.length; ++i) {
            view[i] = data[i];
          }
          return ab;
        },
        text: async () => data.toString('utf-8')
      };
    },
    async delete(key: string) {
      const safeKey = key.replace(/[^a-zA-Z0-9_.-]/g, '_');
      const filePath = path.join(baseDir, safeKey);
      if (fs.existsSync(filePath)) fs.unlinkSync(filePath);
    }
  };
}

export function getR2(event: { platform?: App.Platform | null }): R2Bucket {
  if (event.platform?.env?.R2) {
    return event.platform.env.R2;
  }

  // Dev-only mock R2 (Node.js dev server only — never runs in Cloudflare Workers)
  if (!mockR2Instance) {
    try {
      mockR2Instance = createMockR2();
    } catch (e) {
      // In Workers runtime, require() throws — this is expected
      console.error('Mock R2 unavailable (expected in production Workers):', (e as Error).message);
    }
  }

  if (mockR2Instance) {
    return mockR2Instance as R2Bucket;
  }

  throw new Error('R2 bucket not available');
}

export function getJwtSecret(event: { platform?: App.Platform | null }): string {
  if (!event.platform?.env?.JWT_SECRET) {
    throw new Error('JWT_SECRET not configured');
  }
  return event.platform.env.JWT_SECRET;
}

export function generateToken(byteLength = 16): string {
  const bytes = new Uint8Array(byteLength);
  crypto.getRandomValues(bytes);
  return Array.from(bytes).map((b) => b.toString(16).padStart(2, '0')).join('');
}

export function generateCustomerPin(): string {
  const PIN_DIGITS = 8;
  const RANGE = 100_000_000;
  const MAX_VALID = 0x100000000 - (0x100000000 % RANGE);
  const bytes = new Uint8Array(4);
  let n = MAX_VALID;
  while (n >= MAX_VALID) {
    crypto.getRandomValues(bytes);
    n = new DataView(bytes.buffer).getUint32(0, false);
  }
  return (n % RANGE).toString().padStart(PIN_DIGITS, '0');
}

export function generateActivationCode(): string {
  const CODE_DIGITS = 6;
  const RANGE = 1_000_000;
  const MAX_VALID = 0x100000000 - (0x100000000 % RANGE);
  const bytes = new Uint8Array(4);
  let n = MAX_VALID;
  while (n >= MAX_VALID) {
    crypto.getRandomValues(bytes);
    const view = new DataView(bytes.buffer);
    n = view.getUint32(0, false);
  }
  return (n % RANGE).toString().padStart(CODE_DIGITS, '0');
}

export async function findUnusedActivationCode(
  db: D1Database,
  generate: () => string,
  maxRetries = 50
): Promise<string> {
  for (let attempt = 0; attempt < maxRetries; attempt++) {
    const code = generate();
    const existing = await db.prepare(
      'SELECT 1 FROM provisioning_tokens WHERE activation_code = ? LIMIT 1'
    ).bind(code).first();
    if (!existing) return code;
  }
  throw new Error('Unable to allocate a unique activation code after retries');
}

export async function readAgentApkMeta(event: { platform?: App.Platform | null }): Promise<ApkMeta> {
  return readApkMetaFromR2(event, 'agent-latest.json');
}

async function readApkMetaFromR2(event: { platform?: App.Platform | null }, key: string): Promise<ApkMeta> {
  const r2 = getR2(event);
  const obj = await r2.get(key);
  if (!obj) {
    throw new Error(`APK manifest (${key}) not published yet — run CI to publish the APK to R2`);
  }
  return parseApkMeta(JSON.parse(await obj.text()) as Partial<ApkMeta>);
}

function parseApkMeta(parsed: Partial<ApkMeta>): ApkMeta {
  const url = String(parsed.url ?? '');
  const sha256Base64 = String(parsed.sha256Base64 ?? '');
  const versionName = String(parsed.versionName ?? '');
  const versionCode = Number(parsed.versionCode ?? 0);
  const updatedAt = Number(parsed.updatedAt ?? 0);

  let apkUrl: URL;
  try {
    apkUrl = new URL(url);
  } catch {
    throw new Error('Published APK manifest contains an invalid URL');
  }
  if (apkUrl.protocol !== 'https:') {
    throw new Error('Provisioning APK URL must use HTTPS');
  }
  if (!/^[A-Za-z0-9_-]{43}$/.test(sha256Base64)) {
    throw new Error('Published APK manifest contains an invalid base64url SHA-256 checksum');
  }
  if (parsed.signatureChecksumBase64 && !/^[A-Za-z0-9_-]{43}$/.test(String(parsed.signatureChecksumBase64))) {
    throw new Error('Published APK manifest contains an invalid base64url signing-certificate checksum');
  }
  if (!Number.isSafeInteger(versionCode) || versionCode <= 0 || !versionName || updatedAt <= 0) {
    throw new Error('Published APK manifest is incomplete');
  }

  return {
    url,
    sha256Base64,
    signatureChecksumBase64: parsed.signatureChecksumBase64
      ? String(parsed.signatureChecksumBase64)
      : undefined,
    versionName,
    versionCode,
    updatedAt
  };
}

export async function readApkMeta(event: { platform?: App.Platform | null }): Promise<ApkMeta> {
  return readApkMetaFromR2(event, 'latest.json');
}

type JsonPrimitive = string | number | boolean | null;
type JsonValue = JsonPrimitive | JsonValue[] | { [key: string]: JsonValue };

export interface QrPayloadInput {
  apk: ApkMeta;
  wifiSsid?: string | null;
  wifiPassword?: string | null;
  provisioningToken: string;
  activationCode: string;
  expectedImei: string;
  accountId: string;
  deviceId: string;
  dealerId: string;
  securityPolicy?: DeviceSecurityPolicyPayload;
}

export function buildQrPayload({
  apk,
  wifiSsid,
  wifiPassword,
  provisioningToken,
  activationCode,
  expectedImei,
  accountId,
  deviceId,
  dealerId,
  securityPolicy
}: QrPayloadInput): string {
  // Pin provisioning to the exact, versioned APK bytes and component.
  // Keep the QR payload close to Samsung's documented DO QR contract: component,
  // HTTPS APK URL, package SHA-256 checksum, optional Wi-Fi, and admin extras.
  //
  // The following extras are intentionally NOT included because each has been
  // observed to abort the Samsung Knox Setup Wizard on A-series devices
  // (Android 14-16) with a generic "Something went wrong" error:
  //   * PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM
  //       - Samsung enforces this strictly; a single stale value aborts setup.
  //   * PROVISIONING_SKIP_ENCRYPTION
  //       - Ignored on Android 10+ but Samsung Knox rejects the QR if it
  //         conflicts with the device's encryption policy.
  //   * PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED
  //       - Samsung cannot reliably keep system apps enabled during DO
  //         provisioning and aborts the flow.
  const payload: Record<string, JsonValue> = {
    'android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME': DEVICE_ADMIN_COMPONENT,
    'android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION': apk.url,
    'android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_CHECKSUM': apk.sha256Base64,
    'android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE': {
      schemaVersion: '1',
      provisioningToken,
      activationCode,
      expectedImei,
      accountId,
      deviceId,
      dealerId,
      // IMPORTANT: Never send frpAccountIds in the initial QR on Samsung.
      // FRP must be applied *after* Device Owner is confirmed.
      frpAccountIdsCsv: '',
      securityPolicyVersion: String(securityPolicy?.version ?? 0)
    }
  };

  // Samsung Knox (One UI 6–7, Android 14–16) requires the signing certificate
  // checksum in the QR payload. Without it, Setup Wizard aborts with
  // "Something went wrong". The CI publishes this in latest.json.
  if (apk.signatureChecksumBase64) {
    payload['android.app.extra.PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM'] = apk.signatureChecksumBase64;
  }
  const ssid = wifiSsid?.trim();
  if (ssid) {
    payload['android.app.extra.PROVISIONING_WIFI_SSID'] = ssid;
    payload['android.app.extra.PROVISIONING_WIFI_SECURITY_TYPE'] = wifiPassword ? 'WPA' : 'NONE';
    payload['android.app.extra.PROVISIONING_WIFI_HIDDEN'] = false;
    if (wifiPassword) {
      payload['android.app.extra.PROVISIONING_WIFI_PASSWORD'] = wifiPassword;
    }
  }

  return JSON.stringify(payload);
}