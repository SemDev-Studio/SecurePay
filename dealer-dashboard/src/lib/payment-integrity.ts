/**
 * Payment integrity: exactly-once schema guard, duplicate detection and safe
 * reversal of duplicate ledger rows.
 *
 * Background (issue #12): Paystack charges were credited by up to five racing
 * paths — the webhook, the customer app's verify poll, the agent/dashboard
 * verify poll, USSD and the 5-minute cron sweep. Each did "is payment_id still
 * NULL? → insert payment → set payment_id" as separate statements, so two
 * paths running seconds apart both inserted a row with the same reference.
 * Manual cash had no idempotency at all, so a retried/double-tapped "Record"
 * (OkHttp retryOnConnectionFailure + 15s timeouts on slow networks) produced
 * twin rows. applyPayment is now atomic and keyed; this module cleans up the
 * rows written before the fix.
 *
 * All monetary amounts are in pesewas.
 */
import type { D1Database, D1PreparedStatement } from '@cloudflare/workers-types';
import { v4 as uuidv4 } from 'uuid';

const DAY_MS = 24 * 60 * 60 * 1000;

/** Manual twins are only *suspected* when recorded by the same person this close together. */
export const SUSPECT_WINDOW_SEC = 10 * 60;

let ensurePromise: Promise<void> | null = null;

/**
 * Runtime mirror of migrations/20261019_payment_idempotency.sql so a database
 * that hasn't run the migration never 500s. Idempotent and memoized per isolate.
 */
export function ensurePaymentIntegritySchema(db: D1Database): Promise<void> {
  if (!ensurePromise) {
    ensurePromise = (async () => {
      const info = await db.prepare('PRAGMA table_info(payments)').all();
      const cols = new Set(info.results.map((r: { name?: unknown }) => String(r.name)));
      if (!cols.has('idempotency_key')) {
        await db.prepare('ALTER TABLE payments ADD COLUMN idempotency_key TEXT').run();
      }
      await db.prepare(
        `CREATE UNIQUE INDEX IF NOT EXISTS idx_payments_idempotency_key
           ON payments(idempotency_key) WHERE idempotency_key IS NOT NULL`
      ).run();
      await db.prepare('CREATE INDEX IF NOT EXISTS idx_payments_reference ON payments(reference)').run();
      await db.prepare(`CREATE TABLE IF NOT EXISTS payment_voids (
        id TEXT PRIMARY KEY,
        payment_id TEXT NOT NULL,
        account_id TEXT NOT NULL,
        amount INTEGER NOT NULL,
        method TEXT,
        reference TEXT,
        recorded_by TEXT,
        payment_created_at INTEGER,
        kept_payment_id TEXT,
        balance_reduced INTEGER NOT NULL DEFAULT 0,
        reason TEXT,
        voided_by TEXT NOT NULL,
        voided_at INTEGER NOT NULL DEFAULT (unixepoch())
      )`).run();
      await db.prepare('CREATE INDEX IF NOT EXISTS idx_payment_voids_account ON payment_voids(account_id, voided_at DESC)').run();
      // Key the oldest row of each Paystack reference so legacy rows dedupe too.
      await db.prepare(
        `UPDATE payments
            SET idempotency_key = reference
          WHERE idempotency_key IS NULL
            AND reference LIKE 'paystack:%'
            AND id = (SELECT p2.id FROM payments p2 WHERE p2.reference = payments.reference ORDER BY p2.created_at, p2.id LIMIT 1)
            AND NOT EXISTS (SELECT 1 FROM payments p3 WHERE p3.idempotency_key = payments.reference)`
      ).run();
    })().catch((e) => { ensurePromise = null; throw e; });
  }
  return ensurePromise;
}

export interface DuplicatePayment {
  id: string;
  amount: number;
  method: string;
  reference: string | null;
  recordedBy: string;
  recordedByName: string | null;
  createdAtMillis: number;
}

export interface DuplicateGroup {
  /** 'exact' = same Paystack reference (certain). 'suspected' = same amount/method/recorder within minutes. */
  kind: 'exact' | 'suspected';
  accountId: string;
  customerName: string;
  imei: string | null;
  /** Earliest row — the one that is kept. */
  keep: DuplicatePayment;
  /** Later rows — the candidates to void. */
  extras: DuplicatePayment[];
  excessAmount: number;
}

interface PaymentRow {
  id: string;
  account_id: string;
  amount: number;
  method: string;
  reference: string | null;
  recorded_by: string;
  recorded_by_name: string | null;
  created_at: number;
  customer_name: string;
  imei: string | null;
}

function toPayment(r: PaymentRow): DuplicatePayment {
  return {
    id: r.id,
    amount: Number(r.amount),
    method: String(r.method ?? ''),
    reference: r.reference ?? null,
    recordedBy: String(r.recorded_by ?? ''),
    recordedByName: r.recorded_by_name ?? null,
    createdAtMillis: Number(r.created_at) * 1000
  };
}

const ROW_SELECT = `
  SELECT p.id, p.account_id, p.amount, p.method, p.reference, p.recorded_by, p.created_at,
         dl.name AS recorded_by_name, a.customer_name, d.imei
    FROM payments p
    JOIN accounts a ON a.id = p.account_id
    LEFT JOIN devices d ON d.id = a.device_id
    LEFT JOIN dealers dl ON dl.id = p.recorded_by`;

/** Every duplicate group visible in the given account scope (alias `a`). */
export async function findDuplicateGroups(
  db: D1Database,
  scope: { where: string; params: unknown[] },
  accountId?: string
): Promise<DuplicateGroup[]> {
  const accountClause = accountId ? ' AND p.account_id = ?' : '';
  const accountParams = accountId ? [accountId] : [];

  // Exact: the same Paystack reference credited more than once.
  const exact = await db.prepare(`
    ${ROW_SELECT}
     WHERE ${scope.where}${accountClause}
       AND p.reference LIKE 'paystack:%'
       AND p.reference IN (
         SELECT reference FROM payments
          WHERE reference LIKE 'paystack:%'
          GROUP BY reference HAVING COUNT(*) > 1
       )
     ORDER BY p.reference, p.created_at, p.id
  `).bind(...scope.params, ...accountParams).all<PaymentRow>();

  // Suspected: non-Paystack twins — same account, amount, method and recorder
  // within SUSPECT_WINDOW_SEC of the previous row.
  const manual = await db.prepare(`
    ${ROW_SELECT}
     WHERE ${scope.where}${accountClause}
       AND (p.reference IS NULL OR p.reference NOT LIKE 'paystack:%')
       AND EXISTS (
         SELECT 1 FROM payments q
          WHERE q.account_id = p.account_id AND q.id != p.id
            AND q.amount = p.amount AND q.method = p.method AND q.recorded_by = p.recorded_by
            AND COALESCE(q.reference, '') NOT LIKE 'paystack:%'
            AND ABS(q.created_at - p.created_at) <= ${SUSPECT_WINDOW_SEC}
       )
     ORDER BY p.account_id, p.created_at, p.id
  `).bind(...scope.params, ...accountParams).all<PaymentRow>();

  const groups: DuplicateGroup[] = [];

  const byRef = new Map<string, PaymentRow[]>();
  for (const r of exact.results ?? []) {
    const k = `${r.account_id}|${r.reference}`;
    byRef.set(k, [...(byRef.get(k) ?? []), r]);
  }
  for (const rows of byRef.values()) {
    if (rows.length < 2) continue;
    const [keep, ...extras] = rows;
    groups.push({
      kind: 'exact',
      accountId: keep.account_id,
      customerName: keep.customer_name,
      imei: keep.imei,
      keep: toPayment(keep),
      extras: extras.map(toPayment),
      excessAmount: extras.reduce((s, r) => s + Number(r.amount), 0)
    });
  }

  // Chain manual twins into clusters (A,B within window and B,C within window).
  let cluster: PaymentRow[] = [];
  const flush = () => {
    if (cluster.length > 1) {
      const [keep, ...extras] = cluster;
      groups.push({
        kind: 'suspected',
        accountId: keep.account_id,
        customerName: keep.customer_name,
        imei: keep.imei,
        keep: toPayment(keep),
        extras: extras.map(toPayment),
        excessAmount: extras.reduce((s, r) => s + Number(r.amount), 0)
      });
    }
    cluster = [];
  };
  for (const r of manual.results ?? []) {
    const last = cluster[cluster.length - 1];
    const sameTwin = last
      && last.account_id === r.account_id
      && Number(last.amount) === Number(r.amount)
      && last.method === r.method
      && last.recorded_by === r.recorded_by
      && Number(r.created_at) - Number(last.created_at) <= SUSPECT_WINDOW_SEC;
    if (!sameTwin) flush();
    cluster.push(r);
  }
  flush();

  groups.sort((x, y) => (x.kind === y.kind ? y.keep.createdAtMillis - x.keep.createdAtMillis : x.kind === 'exact' ? -1 : 1));
  return groups;
}

export interface VoidResult {
  paymentId: string;
  accountId: string;
  amount: number;
  /** How much amount_paid actually went down (0 when the twin never inflated the balance). */
  balanceReduced: number;
  warning?: string;
}

/**
 * Remove one payment row and reverse exactly the credit it caused.
 *
 * Racing inserts sometimes overwrote each other's amount_paid (last write
 * wins), so a duplicate row does not always mean the balance was inflated.
 * amount_paid is normally SUM(payments); we keep any off-ledger credit and
 * only take back what the ledger no longer supports:
 *   newPaid = min(paidBefore, ledgerAfter + max(0, paidBefore - ledgerBefore))
 * and pull next_payment_due back by the same number of days.
 */
export async function voidPayment(
  db: D1Database,
  input: { paymentId: string; voidedBy: string; reason: string; keptPaymentId?: string | null }
): Promise<VoidResult> {
  await ensurePaymentIntegritySchema(db);
  const payment = await db.prepare('SELECT * FROM payments WHERE id = ?').bind(input.paymentId)
    .first<Record<string, unknown>>();
  if (!payment) throw new Error('Payment not found');
  const accountId = String(payment.account_id);
  const amount = Number(payment.amount) || 0;

  const account = await db.prepare('SELECT * FROM accounts WHERE id = ?').bind(accountId)
    .first<Record<string, unknown>>();
  if (!account) throw new Error('Account not found');
  const ledger = await db.prepare('SELECT COALESCE(SUM(amount), 0) AS total FROM payments WHERE account_id = ?')
    .bind(accountId).first<{ total: number }>();

  const paidBefore = Number(account.amount_paid) || 0;
  const ledgerBefore = Number(ledger?.total) || 0;
  const ledgerAfter = ledgerBefore - amount;
  const offLedger = Math.max(0, paidBefore - ledgerBefore);
  const newPaid = Math.max(0, Math.min(paidBefore, ledgerAfter + offLedger));
  const reduced = paidBefore - newPaid;

  const total = Number(account.total_loan_amount) || 0;
  const dailyRate = Number(account.daily_rate) || 0;
  const released = Number(account.release_approved ?? 0) === 1;
  const msBack = dailyRate > 0 ? Math.floor((reduced / dailyRate) * DAY_MS) : 0;
  let warning: string | undefined;
  if (released && newPaid < total) {
    warning = 'This account was marked paid off/released. Its balance was corrected, but the release was left in place — review it on the customer page.';
  }

  const nowSec = Math.floor(Date.now() / 1000);
  const ref = payment.reference ? String(payment.reference) : null;
  const keepId = input.keptPaymentId ?? null;

  const statements: D1PreparedStatement[] = [
    db.prepare(`INSERT INTO payment_voids
        (id, payment_id, account_id, amount, method, reference, recorded_by, payment_created_at, kept_payment_id, balance_reduced, reason, voided_by, voided_at)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`).bind(
      uuidv4(), input.paymentId, accountId, amount, String(payment.method ?? ''), ref,
      String(payment.recorded_by ?? ''), Number(payment.created_at) || null, keepId, reduced,
      input.reason.slice(0, 300), input.voidedBy, nowSec
    ),
    // Move links (Paystack audit row, down-payment submission) onto the kept twin.
    db.prepare('UPDATE paystack_transactions SET payment_id = ? WHERE payment_id = ?').bind(keepId, input.paymentId),
    db.prepare(`UPDATE down_payment_submissions SET status = 'cancelled', note = 'Duplicate payment voided', updated_at = ?
                 WHERE reference = ? AND status = 'pending'`).bind(nowSec, `payment:${input.paymentId}`),
    db.prepare('DELETE FROM payments WHERE id = ?').bind(input.paymentId)
  ];
  if (reduced > 0) {
    statements.push(db.prepare(
      `UPDATE accounts
          SET amount_paid = MAX(0, COALESCE(amount_paid, 0) - ?),
              next_payment_due = CASE WHEN COALESCE(release_approved, 0) = 1 THEN next_payment_due ELSE next_payment_due - ? END,
              updated_at = ?
        WHERE id = ?`
    ).bind(reduced, msBack, nowSec, accountId));
  }
  // The kept twin inherits the dedupe key so the reference can never be re-credited.
  if (keepId && ref && ref.toLowerCase().startsWith('paystack:')) {
    statements.push(db.prepare(
      `UPDATE payments SET idempotency_key = ? WHERE id = ? AND idempotency_key IS NULL
          AND NOT EXISTS (SELECT 1 FROM payments p2 WHERE p2.idempotency_key = ?)`
    ).bind(ref, keepId, ref));
  }
  await db.batch(statements);

  return { paymentId: input.paymentId, accountId, amount, balanceReduced: reduced, warning };
}
