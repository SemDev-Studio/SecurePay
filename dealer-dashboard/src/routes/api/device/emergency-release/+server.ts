import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types';
import { getDb, errorResponse } from '$lib/api/server';
import { logActivity } from '$lib/audit';
import { consumeEmergencyReleaseGrant } from '$lib/api/emergency-release';

export const POST: RequestHandler = async ({ request, platform, locals }) => {
  if (!locals.hmacVerified) return errorResponse('HMAC verification required', 401);

  const body = await request.json();
  const accountId = String(body.accountId ?? '').trim();
  const imei = String(body.imei ?? '').trim();

  if (!/^\d{15}$/.test(imei)) return errorResponse('A valid 15-digit IMEI is required', 400);

  const db = getDb({ platform });
  const grant = await consumeEmergencyReleaseGrant(db, imei, accountId);
  if (!grant) {
    return errorResponse('No active emergency release authorization was found for this device', 409);
  }

  const nowSec = Math.floor(Date.now() / 1000);
  await db.prepare("UPDATE devices SET status = 'released' WHERE imei = ?")
    .bind(imei).run();

  await logActivity(db, {
    actor: { id: grant.created_by || 'device', name: grant.created_by_name || 'Emergency release', role: 'SUPER_ADMIN' },
    action: 'EMERGENCY_RELEASE_COMPLETED',
    details: `Emergency release completed on device ${imei}`,
    accountId: grant.account_id || undefined,
    imei
  });

  return json({ ok: true, releasedAt: nowSec * 1000, serverTime: Date.now() });
};
