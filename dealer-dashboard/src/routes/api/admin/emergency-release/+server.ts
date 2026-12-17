import { json } from '@sveltejs/kit';
import type { RequestHandler } from './$types';
import { getDb, errorResponse } from '$lib/api/server';
import { canReleaseOrDeleteAccount } from '$lib/auth';
import { logActivity } from '$lib/audit';
import {
  createEmergencyReleaseGrant,
  listActiveEmergencyGrants,
  revokeEmergencyReleaseGrant
} from '$lib/api/emergency-release';

function requireAdmin(locals: App.Locals): Response | null {
  if (!locals.dealer) return errorResponse('Unauthorized', 401);
  if (!canReleaseOrDeleteAccount(locals.dealer.role)) {
    return errorResponse('Only branch admins and above can manage emergency releases', 403);
  }
  return null;
}

function grantPayload(grant: Record<string, unknown>) {
  return {
    id: grant.id,
    accountId: grant.account_id,
    imei: grant.imei,
    deviceId: grant.device_id,
    reason: grant.reason,
    createdBy: grant.created_by,
    createdByName: grant.created_by_name,
    createdAt: Number(grant.created_at) * 1000,
    expiresAt: grant.expires_at == null ? null : Number(grant.expires_at) * 1000
  };
}

export const GET: RequestHandler = async ({ locals, platform }) => {
  const denied = requireAdmin(locals);
  if (denied) return denied;
  const db = getDb({ platform });
  const grants = await listActiveEmergencyGrants(db);
  return json({ grants: grants.map((grant) => grantPayload(grant as unknown as Record<string, unknown>)) });
};

export const POST: RequestHandler = async ({ request, locals, platform }) => {
  const denied = requireAdmin(locals);
  if (denied) return denied;

  const body = await request.json().catch(() => ({}));
  const imei = String(body.imei ?? '').trim();
  const accountId = String(body.accountId ?? '').trim();
  const reason = String(body.reason ?? '').trim();

  if (!/^\d{15}$/.test(imei)) return errorResponse('A valid 15-digit IMEI is required', 400);

  const db = getDb({ platform });
  const device = await db.prepare('SELECT id, imei, model FROM devices WHERE imei = ?')
    .bind(imei).first<{ id: string; imei: string; model: string }>();
  if (!device) return errorResponse('Device not found', 404);

  const account = await db.prepare('SELECT id FROM accounts WHERE device_id = ?')
    .bind(device.id).first<{ id: string }>();
  if (account) {
    return errorResponse('This device still has an active account. Use the normal release action instead.', 409);
  }

  const grant = await createEmergencyReleaseGrant(db, {
    imei,
    accountId,
    deviceId: device.id,
    reason: reason || 'Accidental account deletion',
    createdBy: locals.dealer!.id,
    createdByName: locals.dealer!.name
  });

  await logActivity(db, {
    actor: locals.dealer!,
    action: 'EMERGENCY_RELEASE_GRANTED',
    details: `Emergency release authorized for ${device.imei} (${device.model}); ${grant.reason}`,
    imei: device.imei
  });

  return json({ success: true, grant: grantPayload(grant as unknown as Record<string, unknown>) });
};

export const DELETE: RequestHandler = async ({ request, url, locals, platform }) => {
  const denied = requireAdmin(locals);
  if (denied) return denied;

  const body = await request.json().catch(() => ({}));
  const imei = String(body.imei ?? url.searchParams.get('imei') ?? '').trim();
  if (!/^\d{15}$/.test(imei)) return errorResponse('A valid 15-digit IMEI is required', 400);

  const db = getDb({ platform });
  const revoked = await revokeEmergencyReleaseGrant(db, imei);
  if (!revoked) return errorResponse('No active emergency release grant was found', 404);

  await logActivity(db, {
    actor: locals.dealer!,
    action: 'EMERGENCY_RELEASE_REVOKED',
    details: `Emergency release authorization revoked for ${imei}`,
    imei
  });

  return json({ success: true, imei });
};
