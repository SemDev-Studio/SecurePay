/**
 * Shared payment application logic used by both manual payments recorded in
 * the dashboard and Paystack webhook-driven payments.
 *
 * All monetary amounts are in pesewas (GHS subunit).
 */
import type { D1Database, D1PreparedStatement } from '@cloudflare/workers-types';
import { v4 as uuidv4 } from 'uuid';
import { notifyPaymentSuccess, type PushEnv } from '$lib/notify';
import { ensureDownPaymentSchema } from '$lib/api/server';
import { ensurePaymentIntegritySchema } from '$lib/payment-integrity';

const DAY_MS = 24 * 60 * 60 * 1000;

const RELEASE_HORIZON_SEC = 10 * 365 * 24 * 60 * 60;

export interface ApplyPaymentInput {
  db: D1Database;
  accountId: string;
  amount: number;          // pesewas
  method: string;          // e.g. 'MOBILE_MONEY', 'CARD', 'CASH', 'BANK'
  reference?: string;
  recordedBy: string;      // dealer id or 'paystack'
  /**
   * Exactly-once key. Two calls with the same key credit the account once.
   * Defaults to the reference for Paystack payments (`paystack:<ref>`), so the
   * webhook, the app's verify poll, USSD and the cron sweep can all race on
   * the same charge safely. Manual payments pass a client-generated key.
   */
  idempotencyKey?: string;
  /** Platform env (FCM credentials) — when present, fires the customer/agent triggers. */
  env?: PushEnv;
}

export interface ApplyPaymentResult {
  paymentId: string;
  newAmountPaid: number;
  newDue: number;          // epoch millis
  paidOff: boolean;
  /** True when this key/reference was already credited; nothing was written. */
  duplicate: boolean;
}

/**
 * The dedupe key for a payment: explicit key first, then a Paystack reference.
 * Free-text references typed by agents (receipt numbers, "cash") are NOT keys —
 * two different payments may legitimately share them.
 */
export function paymentIdempotencyKey(input: { idempotencyKey?: string | null; reference?: string | null }): string | null {
  const explicit = String(input.idempotencyKey ?? '').trim();
  if (explicit) return explicit.slice(0, 160);
  const ref = String(input.reference ?? '').trim();
  if (ref.toLowerCase().startsWith('paystack:')) return ref;
  return null;
}

/** Existing payment already holding this key (or legacy row with the same Paystack reference). */
export async function findPaymentByKey(db: D1Database, key: string): Promise<{ id: string; account_id: string } | null> {
  return db.prepare(
    `SELECT id, account_id FROM payments
      WHERE idempotency_key = ?1 OR (reference = ?1 AND reference LIKE 'paystack:%')
      ORDER BY created_at ASC LIMIT 1`
  ).bind(key).first<{ id: string; account_id: string }>();
}

async function accountSnapshot(db: D1Database, accountId: string) {
  const row = await db.prepare(
    `SELECT amount_paid, total_loan_amount, next_payment_due FROM accounts WHERE id = ?`
  ).bind(accountId).first<Record<string, unknown>>();
  const amountPaid = Number(row?.amount_paid) || 0;
  const total = Number(row?.total_loan_amount) || 0;
  return { amountPaid, newDue: Number(row?.next_payment_due) || 0, paidOff: total > 0 && amountPaid >= total };
}

/**
 * Apply a payment to an account: insert payments row, update amount_paid,
 * advance next_payment_due, unlock if locked, auto-release if paid off.
 *
 * Exactly-once: the payment row insert and every account mutation run in ONE
 * D1 batch (a single transaction) and are all conditional on the insert having
 * actually happened. A second caller with the same key inserts nothing, so the
 * account is not touched again — no duplicate ledger rows, no double credit.
 * Balances are computed in SQL from the row's current values (amount_paid =
 * amount_paid + ?) so concurrent different payments can't overwrite each other.
 *
 * Does NOT check account scoping — caller must authorize before calling.
 */
export async function applyPayment(input: ApplyPaymentInput): Promise<ApplyPaymentResult> {
  const { db, accountId, amount, method, reference, recordedBy } = input;

  // The down-payment table must exist before any payment (an agent-cash batch
  // or a webhook) writes a submission into it on a first-time database.
  await ensureDownPaymentSchema(db);
  await ensurePaymentIntegritySchema(db);

  const key = paymentIdempotencyKey(input);
  if (key) {
    const prior = await findPaymentByKey(db, key);
    if (prior) {
      return { paymentId: prior.id, ...(await accountSnapshot(db, prior.account_id)), duplicate: true };
    }
  }

  const account = await db.prepare(
    `SELECT * FROM accounts WHERE id = ?`
  ).bind(accountId).first<Record<string, unknown>>();
  if (!account) throw new Error('Account not found');

  if (!Number.isFinite(amount) || amount <= 0) throw new Error('Amount must be positive');
  const currentPaid = Number(account.amount_paid) || 0;
  const totalLoan = Number(account.total_loan_amount) || 0;
  const remaining = Math.max(0, totalLoan - currentPaid);
  if (amount > remaining + 1) throw new Error('Payment exceeds remaining loan balance');

  const dailyRate = Number(account.daily_rate);
  if (!Number.isFinite(dailyRate) || dailyRate <= 0) throw new Error('Account daily rate is invalid');

  const now = Date.now();
  const nowSec = Math.floor(now / 1000);
  const msExtended = Math.floor((amount / dailyRate) * DAY_MS);
  const releaseDue = (nowSec + RELEASE_HORIZON_SEC) * 1000;

  // First-payment-as-down-payment rule: until the required down payment is
  // settled, every payment accumulates toward it. The account only unlocks once
  // amount_paid covers down_payment (or an admin confirmed an agent's cash
  // submission), so partial payments keep the phone locked.
  const dpRequired = Number(account.down_payment ?? 0) || 0;
  const dpStatus = String(account.down_payment_status ?? '').trim().toUpperCase();
  const dpSettledBefore = dpRequired <= 0 || dpStatus === 'CONFIRMED' || currentPaid >= dpRequired;
  const settlesDownPayment = dpRequired > 0 && !dpSettledBefore && currentPaid + amount >= dpRequired;

  // A payment source is trusted to auto-confirm a down payment when the money
  // went through Paystack (system channels) or was recorded by a non-agent.
  const SYSTEM_SOURCES = new Set(['paystack', 'paystack-sync', 'ussd', 'web-portal', 'customer-app']);
  const recordedByKey = String(recordedBy ?? '').trim();
  let recorderIsAgent = false;
  if (recordedByKey && !SYSTEM_SOURCES.has(recordedByKey)) {
    const dealer = await db.prepare('SELECT role FROM dealers WHERE id = ?')
      .bind(recordedByKey).first<{ role?: string }>();
    if (dealer) recorderIsAgent = String(dealer.role ?? '').toUpperCase() === 'AGENT';
  }
  const trustedSource = Boolean(recordedByKey) && !recorderIsAgent;

  const paymentId = uuidv4();
  // Every follow-up statement is gated on this: it is true only inside the
  // batch that actually inserted the row.
  const INSERTED = `EXISTS (SELECT 1 FROM payments WHERE id = '${paymentId}')`;

  const statements: D1PreparedStatement[] = [
    db.prepare(
      `INSERT INTO payments (id, account_id, amount, method, reference, recorded_by, created_at, idempotency_key)
       SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8
        WHERE ?8 IS NULL OR NOT EXISTS (
          SELECT 1 FROM payments WHERE idempotency_key = ?8 OR (reference = ?8 AND reference LIKE 'paystack:%')
        )`
    ).bind(
      paymentId,
      accountId,
      amount,
      method,
      reference || null,
      recordedBy,
      nowSec,
      key
    ),
    db.prepare(
      `UPDATE accounts
          SET next_payment_due = CASE
                WHEN COALESCE(amount_paid, 0) + ?1 >= total_loan_amount THEN ?2
                ELSE MAX(COALESCE(next_payment_due, 0), ?3) + ?4
              END,
              release_approved = CASE WHEN COALESCE(amount_paid, 0) + ?1 >= total_loan_amount THEN 1 ELSE COALESCE(release_approved, 0) END,
              release_approved_at = CASE WHEN COALESCE(amount_paid, 0) + ?1 >= total_loan_amount THEN COALESCE(release_approved_at, ?5) ELSE release_approved_at END,
              amount_paid = COALESCE(amount_paid, 0) + ?1,
              locked_by_dealer = 0,
              updated_at = ?5
        WHERE id = ?6 AND ${INSERTED}`
    ).bind(amount, releaseDue, now, msExtended, nowSec, accountId)
  ];

  // An agent's cash toward an unsettled down payment lands on the ledger but
  // cannot self-confirm: surface it as a pending submission so an admin can
  // verify and confirm (or Paystack settlement auto-confirms it later).
  if (dpRequired > 0 && !dpSettledBefore && recorderIsAgent) {
    statements.push(db.prepare(
      `INSERT INTO down_payment_submissions
         (id, account_id, device_id, agent_id, amount, status, method, reference, submitted_at, created_at, updated_at)
       SELECT ?, ?, ?, ?, ?, 'pending', ?, ?, ?, ?, ?
        WHERE ${INSERTED}`
    ).bind(
      uuidv4(),
      accountId,
      String(account.device_id ?? ''),
      recordedByKey,
      amount,
      String(method ?? 'cash'),
      `payment:${paymentId}`,
      nowSec,
      nowSec,
      nowSec
    ));
  }

  // Verified money reached the down-payment threshold: confirm it so the phone
  // unlocks (no admin needed online). Idempotent — a one-shot transition.
  let pendingAgents: string[] = [];
  if (settlesDownPayment && trustedSource) {
    const confirmBy = SYSTEM_SOURCES.has(recordedByKey) ? null : recordedByKey;
    try {
      const subs = await db.prepare(
        `SELECT DISTINCT agent_id FROM down_payment_submissions
          WHERE account_id = ? AND status = 'pending'`
      ).bind(accountId).all<{ agent_id: string }>();
      pendingAgents = (subs.results ?? []).map((s) => s.agent_id).filter(Boolean);
    } catch (error) {
      console.error('[applyPayment] pending submission lookup failed', error);
    }
    statements.push(
      db.prepare(
        `UPDATE down_payment_submissions
            SET status = 'confirmed', confirmed_by = ?, confirmed_at = ?, updated_at = ?
          WHERE account_id = ? AND status = 'pending' AND ${INSERTED}`
      ).bind(confirmBy, nowSec, nowSec, accountId),
      db.prepare(
        `UPDATE accounts
            SET down_payment_status = 'confirmed',
                down_payment_confirmed_by = ?,
                down_payment_confirmed_at = ?
          WHERE id = ? AND COALESCE(down_payment_status, '') != 'confirmed' AND ${INSERTED}`
      ).bind(confirmBy, nowSec, accountId)
    );
    // Notify the submitting agent(s) that their collection was auto-confirmed.
    for (const agentId of pendingAgents) {
      statements.push(db.prepare(
        `INSERT INTO notifications (id, recipient_id, type, title, message, related_entity_type, related_entity_id, created_at)
         SELECT ?, ?, 'DOWN_PAYMENT_CONFIRMED', 'Down payment confirmed', ?, 'account', ?, ?
          WHERE ${INSERTED}`
      ).bind(
        uuidv4(),
        agentId,
        `Your down payment for this account has been auto-confirmed after Paystack settlement. The phone can now be provisioned.`,
        accountId,
        nowSec
      ));
    }
  }

  try {
    await db.batch(statements);
  } catch (error) {
    // The unique index on idempotency_key is the last line of defence: if a
    // concurrent request won the race the whole batch rolls back here.
    if (key && /unique|constraint/i.test(String(error))) {
      const prior = await findPaymentByKey(db, key);
      if (prior) return { paymentId: prior.id, ...(await accountSnapshot(db, prior.account_id)), duplicate: true };
    }
    throw error;
  }

  const inserted = await db.prepare('SELECT 1 AS ok FROM payments WHERE id = ?').bind(paymentId).first();
  if (!inserted) {
    const prior = key ? await findPaymentByKey(db, key) : null;
    if (!prior) throw new Error('Payment could not be recorded');
    return { paymentId: prior.id, ...(await accountSnapshot(db, prior.account_id)), duplicate: true };
  }

  const snap = await accountSnapshot(db, accountId);

  // Automated triggers: customer payment confirmation push + agent alert.
  // Fired only for the request that actually credited the money.
  await notifyPaymentSuccess(db, input.env, { accountId, paymentId, amount, recordedBy });

  return { paymentId, newAmountPaid: snap.amountPaid, newDue: snap.newDue, paidOff: snap.paidOff, duplicate: false };
}
