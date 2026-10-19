import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types';
import { getDb, errorResponse, ensureDownPaymentSchema } from '$lib/api/server';
import { canAdministerAgents, getAccountScopeFilter } from '$lib/auth';
import { findDuplicateGroups, voidPayment, type DuplicateGroup, type VoidResult } from '$lib/payment-integrity';
import { logActivity } from '$lib/audit';
import { cedisLabel } from '$lib/notify';

/**
 * GET  /api/payments/duplicates[?accountId=]  — duplicate payment groups in scope.
 * POST /api/payments/duplicates
 *   { action: 'fix-exact' }                         void every extra row of a
 *                                                   Paystack reference credited twice
 *   { action: 'void', paymentIds: [...], reason }  void specific rows (suspected twins)
 *
 * Admins only (Super Admin / agency owner / branch admin). Every void is
 * written to payment_voids and the activity log, and reverses only the credit
 * the duplicate actually caused (see voidPayment).
 */
export const GET: RequestHandler = async ({ locals, platform, url }) => {
  if (!locals.dealer) return errorResponse('Unauthorized', 401);
  if (!canAdministerAgents(locals.dealer.role)) return errorResponse('Only administrators can review duplicate payments', 403);
  const db = getDb({ platform });
  const scope = getAccountScopeFilter(locals.dealer, 'a');
  const accountId = url.searchParams.get('accountId')?.trim() || undefined;
  const groups = await findDuplicateGroups(db, scope, accountId);
  return json({
    groups,
    summary: {
      exactGroups: groups.filter((g) => g.kind === 'exact').length,
      suspectedGroups: groups.filter((g) => g.kind === 'suspected').length,
      exactExcess: groups.filter((g) => g.kind === 'exact').reduce((s, g) => s + g.excessAmount, 0),
      suspectedExcess: groups.filter((g) => g.kind === 'suspected').reduce((s, g) => s + g.excessAmount, 0)
    }
  });
};

export const POST: RequestHandler = async ({ locals, platform, request }) => {
  if (!locals.dealer) return errorResponse('Unauthorized', 401);
  if (!canAdministerAgents(locals.dealer.role)) return errorResponse('Only administrators can void payments', 403);
  const dealer = locals.dealer;
  const body = await request.json().catch(() => ({})) as { action?: string; paymentIds?: unknown; reason?: unknown };
  const db = getDb({ platform });
  await ensureDownPaymentSchema(db);
  const scope = getAccountScopeFilter(dealer, 'a');
  const groups = await findDuplicateGroups(db, scope);

  // Only rows that are currently a detected extra (never the kept original)
  // can be voided, and only inside the caller's scope.
  const extraToGroup = new Map<string, DuplicateGroup>();
  for (const g of groups) for (const e of g.extras) extraToGroup.set(e.id, g);

  let targets: string[];
  let reason: string;
  if (body.action === 'fix-exact') {
    targets = groups.filter((g) => g.kind === 'exact').flatMap((g) => g.extras.map((e) => e.id));
    reason = 'Duplicate Paystack credit (same reference)';
  } else if (body.action === 'void') {
    const ids = Array.isArray(body.paymentIds) ? body.paymentIds.map((v) => String(v)) : [];
    targets = [...new Set(ids)].filter((id) => extraToGroup.has(id));
    if (targets.length === 0) return errorResponse('None of these payments is a detected duplicate in your scope', 400);
    const custom = typeof body.reason === 'string' ? body.reason.trim() : '';
    reason = custom || 'Duplicate payment (same amount recorded twice)';
  } else {
    return errorResponse('Unknown action', 400);
  }

  const voided: VoidResult[] = [];
  const failed: { paymentId: string; error: string }[] = [];
  for (const id of targets) {
    const g = extraToGroup.get(id)!;
    try {
      const r = await voidPayment(db, { paymentId: id, voidedBy: dealer.id, reason, keptPaymentId: g.keep.id });
      voided.push(r);
      await logActivity(db, {
        actor: dealer,
        action: 'PAYMENT_VOIDED',
        details: `Voided duplicate ${cedisLabel(r.amount)} (${g.kind === 'exact' ? g.keep.reference : 'manual twin'}); balance corrected by ${cedisLabel(r.balanceReduced)}`,
        customerName: g.customerName,
        accountId: g.accountId,
        imei: g.imei
      });
    } catch (error) {
      failed.push({ paymentId: id, error: error instanceof Error ? error.message : String(error) });
    }
  }

  return json({
    ok: failed.length === 0,
    voided: voided.length,
    balanceCorrected: voided.reduce((s, r) => s + r.balanceReduced, 0),
    warnings: voided.filter((r) => r.warning).map((r) => ({ accountId: r.accountId, warning: r.warning })),
    failed
  });
};
