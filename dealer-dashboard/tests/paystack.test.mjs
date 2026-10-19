import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHmac, webcrypto } from 'node:crypto';
import { readFileSync } from 'node:fs';
import ts from 'typescript';
if (!globalThis.crypto) globalThis.crypto = webcrypto;
const compiled = ts.transpileModule(readFileSync('src/lib/paystack.ts', 'utf8'), {
  compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 }
}).outputText;
const { verifyWebhookSignatureAsync, verifyTransaction } = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString('base64')}`);
test('real Paystack SHA512 signatures pass; altered bodies and SHA256 fail', async () => {
  const body = '{"event":"charge.success","data":{"reference":"r"}}';
  const secret = 'test-only-secret';
  const signature = createHmac('sha512', secret).update(body).digest('hex');
  assert.equal(await verifyWebhookSignatureAsync(body, signature, secret), true);
  assert.equal(await verifyWebhookSignatureAsync(body + ' ', signature, secret), false);
  assert.equal(await verifyWebhookSignatureAsync(body, createHmac('sha256', secret).update(body).digest('hex'), secret), false);
  assert.equal(await verifyWebhookSignatureAsync(body, null, secret), false);
});
test('settlement verification rejects reference, currency and subunit mismatches', async () => {
  const original = globalThis.fetch;
  try {
    for (const data of [
      { status: 'success', reference: 'wrong', currency: 'GHS', amount: 1500 },
      { status: 'success', reference: 'r', currency: 'NGN', amount: 1500 },
      { status: 'success', reference: 'r', currency: 'GHS', amount: 1.5 }
    ]) {
      globalThis.fetch = async () => new Response(JSON.stringify({ status: true, data }));
      await assert.rejects(verifyTransaction('r', 'test-only-secret'));
    }
    globalThis.fetch = async () => new Response(JSON.stringify({ status: true,
      data: { status: 'success', reference: 'r', currency: 'GHS', amount: 1500 } }));
    assert.equal((await verifyTransaction('r', 'test-only-secret')).amount, 1500);
  } finally { globalThis.fetch = original; }
});
