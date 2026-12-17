import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types';
import { getDb, computeAccountStatus, errorResponse, releaseFields, downPaymentSettled, getDealerSecurityPolicy, getPaystackSecret } from '$lib/api/server';
import { requeryPendingPayments } from '$lib/paystack-sync';
import { getActiveEmergencyGrant } from '$lib/api/emergency-release';

/**
 * Device-scoped account endpoint.
 *
 * Customer devices must never call the dealer-only /api/accounts/:id route. This
 * endpoint is HMAC-protected by hooks.server.ts and additionally binds accountId
 * to the enrolled IMEI supplied by the managed device.
 */
export const GET: RequestHandler = async ({ url, platform, locals }) => {
  if (!locals.hmacVerified) return errorResponse('HMAC verification required', 401);

  const accountId = String(url.searchParams.get('accountId') ?? '').trim();
  const imei = String(url.searchParams.get('imei') ?? '').trim();
  if (!accountId || !/^\d{15}$/.test(imei)) {
    return errorResponse('A valid accountId and 15-digit IMEI are required', 400);
  }

  const db = getDb({ platform });

  // Self-heal: sweep any approved-but-unapplied Paystack payments for this
  // account so the app shows the credited balance without a manual sync.
  try {
    const psSecret = getPaystackSecret({ platform });
    if (psSecret) {
      const synced = await requeryPendingPayments(db, psSecret, { accountId });
      if (synced.some((r) => r.applied)) console.log('[device-account] credited pending payment(s) for', accountId);
    }
  } catch (e) {
    console.error('[device-account] paystack sync failed', e);
  }

  const row = await db.prepare(`
    SELECT a.*, d.imei, d.model AS device_model, COALESCE(p.name, 'Custom') AS plan_name
      FROM accounts a
      JOIN devices d ON d.id = a.device_id
      LEFT JOIN plans p ON p.id = a.plan_id
     WHERE a.id = ? AND d.imei = ?
  `).bind(accountId, imei).first();

  if (!row) {
    const grant = await getActiveEmergencyGrant(db, imei, accountId);
    if (grant && locals.hmacScope === 'device') {
      const device = await db.prepare('SELECT model FROM devices WHERE imei = ?')
        .bind(imei).first<{ model: string }>();
      const now = Date.now();
      return json({
        id: accountId,
        customerName: 'Released Device',
        nationalId: '',
        phoneNumber: '',
        imei,
        deviceModel: device?.model ?? 'Android Device',
        planName: 'Released',
        totalLoanAmount: 0,
        amountPaid: 0,
        remainingBalance: 0,
        dailyRate: 0,
        nextPaymentDueEpochMillis: now + 365 * 24 * 60 * 60 * 1000,
        status: 'RELEASED',
        lockedByDealer: 0,
        isStolen: false,
        downPayment: 0,
        termDays: 0,
        currencyCode: 'GHS',
        createdAt: Number(grant.created_at) * 1000,
        updatedAt: now,
        agreementText: null,
        consentAt: null,
        releaseApproved: true,
        releaseApprovedAt: Number(grant.created_at) * 1000,
        releasedAt: null,
        securityPolicy: { version: 0, frpEnabled: false, frpAccountIds: [] },
        serverTime: now
      });
    }
    return errorResponse('Device account not found', 404);
  }

  const nextPaymentDue = Number(row.next_payment_due);
  const amountPaid = Number(row.amount_paid);
  const securityPolicy = await getDealerSecurityPolicy({ platform }, String(row.dealer_id));
  const totalLoanAmount = Number(row.total_loan_amount);
  const isStolen = Number(row.is_stolen ?? 0) === 1;
  const lockedByDealer = Number(row.locked_by_dealer) === 1 || isStolen || !downPaymentSettled(row as Record<string, unknown>);

  return json({
    id: row.id,
    customerName: row.customer_name,
    nationalId: row.national_id,
    phoneNumber: row.phone_number,
    imei: row.imei,
    deviceModel: row.device_model,
    planName: row.plan_name,
    totalLoanAmount,
    amountPaid,
    remainingBalance: Math.max(0, totalLoanAmount - amountPaid),
    dailyRate: Number(row.daily_rate),
    nextPaymentDueEpochMillis: nextPaymentDue,
    status: computeAccountStatus(row as Record<string, unknown>),
    lockedByDealer: lockedByDealer ? 1 : 0,
    isStolen,
    downPayment: Number(row.down_payment),
    termDays: Number(row.term_days),
    currencyCode: String(row.currency_code || 'GHS'),
    createdAt: Number(row.created_at) * 1000,
    updatedAt: Number(row.updated_at) * 1000,
    // The exact agreement text the customer signed at enrollment, so the
    // customer app can present it on demand ("loan agreement details").
    agreementText: (row.agreement_text as string | null) ?? null,
    consentAt: row.consent_at == null ? null : Number(row.consent_at) * 1000,
    ...releaseFields(row as Record<string, unknown>),
    securityPolicy,
    serverTime: Date.now()
  });
};
