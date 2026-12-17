import { createHash } from 'crypto';
import type { D1Database } from '@cloudflare/workers-types';

export function paymentReferenceForKey(prefix: string, accountId: string, key: string): string {
  const digest = createHash('sha256').update(`${accountId}:${key}`).digest('hex').slice(0, 24);
  return `${prefix}_${digest}`;
}

export async function findPaystackTransaction(
  db: D1Database,
  reference: string
): Promise<{ reference: string; access_code: string | null; status: string } | null> {
  return db.prepare(
    'SELECT reference, access_code, status FROM paystack_transactions WHERE reference = ?'
  ).bind(reference).first<{ reference: string; access_code: string | null; status: string }>();
}
