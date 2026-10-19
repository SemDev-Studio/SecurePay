import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { DatabaseSync } from 'node:sqlite';
import ts from 'typescript';

// Execute the real payment implementation with D1's transactional batch
// contract backed by SQLite. No mocked payment/balance arithmetic.
let notifications = 0;
globalThis.paymentTestNotify = async () => { notifications++; };
const source = readFileSync('src/lib/payments.ts', 'utf8')
  .replace("import { v4 as uuidv4 } from 'uuid';", "import { randomUUID as uuidv4 } from 'node:crypto';")
  .replace("import { notifyPaymentSuccess, type PushEnv } from '$lib/notify';", 'const notifyPaymentSuccess = globalThis.paymentTestNotify;')
  .replace("import { ensureDownPaymentSchema } from '$lib/api/server';", 'const ensureDownPaymentSchema = async () => {};');
const compiled = ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 } }).outputText;
const { applyPayment } = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString('base64')}`);
const migration = readFileSync('migrations/20261019_payment_integrity.sql', 'utf8');
function fixture({ legacy = false, total = 250000 } = {}) {
  const sql = new DatabaseSync(':memory:');
  sql.exec(`PRAGMA foreign_keys=ON;
    CREATE TABLE accounts (id TEXT PRIMARY KEY, amount_paid INTEGER, total_loan_amount INTEGER, daily_rate INTEGER,
      next_payment_due INTEGER, down_payment INTEGER, down_payment_status TEXT, device_id TEXT,
      locked_by_dealer INTEGER, release_approved INTEGER, release_approved_at INTEGER, updated_at INTEGER,
      down_payment_confirmed_by TEXT, down_payment_confirmed_at INTEGER);
    CREATE TABLE payments (id TEXT PRIMARY KEY, account_id TEXT REFERENCES accounts(id), amount INTEGER,
      method TEXT, reference TEXT, recorded_by TEXT, created_at INTEGER);
    CREATE TABLE dealers (id TEXT PRIMARY KEY, role TEXT);
    CREATE TABLE down_payment_submissions (id TEXT PRIMARY KEY, account_id TEXT, device_id TEXT, agent_id TEXT,
      amount INTEGER, status TEXT, method TEXT, reference TEXT, submitted_at INTEGER, created_at INTEGER,
      updated_at INTEGER, confirmed_by TEXT, confirmed_at INTEGER, note TEXT);
    CREATE TABLE notifications (id TEXT, recipient_id TEXT, type TEXT, title TEXT, message TEXT,
      related_entity_type TEXT, related_entity_id TEXT, created_at INTEGER);
    INSERT INTO accounts VALUES ('a', 0, ${total}, 1500, 2000000000000, 0, 'confirmed', 'd', 1, 0, NULL, 0, NULL, NULL);
    INSERT INTO dealers VALUES ('agent', 'AGENT');
    ALTER TABLE accounts ADD COLUMN enrolled_by TEXT;
    ALTER TABLE accounts ADD COLUMN agency_id TEXT;
    ALTER TABLE accounts ADD COLUMN branch_id TEXT;
    CREATE TABLE devices (id TEXT PRIMARY KEY, imei TEXT, model TEXT);
    INSERT INTO devices VALUES ('d', '123456789012345', 'Test device');`);
  if (legacy) sql.exec(`INSERT INTO payments VALUES ('old1','a',1500,'MOBILE_MONEY','paystack:old','paystack',1);
    INSERT INTO payments VALUES ('old2','a',1500,'MOBILE_MONEY','paystack:old','paystack',2);
    UPDATE accounts SET amount_paid=3000;`);
  sql.exec(migration);
  let failAfterInsert = false;
  const db = {
    prepare(query) {
      let params = [];
      return {
        bind(...args) { params = args; return this; },
        async first() { return sql.prepare(query).get(...params) || null; },
        async all() { return { results: sql.prepare(query).all(...params) }; },
        async run() { return this.execute(); },
        execute() {
          const result = sql.prepare(query).run(...params);
          if (failAfterInsert && query.includes('INSERT INTO payments')) {
            failAfterInsert = false;
            throw new Error('Injected failure after ledger insert');
          }
          return result;
        }
      };
    },
    async batch(statements) {
      sql.exec('BEGIN');
      try { const results = statements.map(s => s.execute()); sql.exec('COMMIT'); return results; }
      catch (error) { sql.exec('ROLLBACK'); throw error; }
    }
  };
  return { db, sql, failNext() { failAfterInsert = true; } };
}
const payment = (f, reference, extra = {}) => applyPayment({ db: f.db, accountId: 'a', amount: 1500,
  method: 'MOBILE_MONEY', recordedBy: 'paystack', reference, ...extra });
const scalar = (f, q) => Object.values(f.sql.prepare(q).get())[0];

test('webhook/poll/sweep race produces one ledger entry and one notification', async () => {
  const f = fixture(); const before = notifications;
  const results = await Promise.all(Array.from({ length: 5 }, () => payment(f, 'paystack:same')));
  assert.equal(new Set(results.map(r => r.paymentId)).size, 1);
  assert.equal(scalar(f, 'SELECT count(*) FROM payments'), 1);
  assert.equal(scalar(f, 'SELECT amount_paid FROM accounts'), 1500);
  assert.equal(scalar(f, 'SELECT next_payment_due FROM accounts'), 2000086400000);
  assert.equal(notifications - before, 1);
  assert.equal(scalar(f, 'SELECT count(*) FROM payment_application_guards'), 0);
});
test('distinct simultaneous payments retain both credits and both due extensions', async () => {
  const f = fixture(); await Promise.all([payment(f, 'paystack:1'), payment(f, 'paystack:2')]);
  assert.equal(scalar(f, 'SELECT amount_paid FROM accounts'), 3000);
  assert.equal(scalar(f, 'SELECT next_payment_due FROM accounts'), 2000172800000);
});
test('replay after final payoff returns original payment before remaining-balance validation', async () => {
  const f = fixture({ total: 1500 }); const first = await payment(f, 'paystack:final');
  const replay = await payment(f, 'paystack:final');
  assert.equal(replay.paymentId, first.paymentId); assert.equal(replay.alreadyApplied, true);
  assert.equal(scalar(f, 'SELECT release_approved FROM accounts'), 1);
});
test('competing distinct final payments cannot overcredit a loan', async () => {
  const f = fixture({ total: 1500 });
  const results = await Promise.allSettled([payment(f, 'p1'), payment(f, 'p2')]);
  assert.equal(results.filter(r => r.status === 'fulfilled').length, 1);
  assert.equal(scalar(f, 'SELECT amount_paid FROM accounts'), 1500);
});
test('failed batch rolls back receipt, ledger, balance, and permits retry', async () => {
  const f = fixture(); f.failNext(); await assert.rejects(payment(f, 'retry'), /Injected failure/);
  assert.equal(scalar(f, 'SELECT count(*) FROM payment_receipts'), 0);
  assert.equal(scalar(f, 'SELECT count(*) FROM payments'), 0);
  assert.equal(scalar(f, 'SELECT amount_paid FROM accounts'), 0);
  await payment(f, 'retry'); assert.equal(scalar(f, 'SELECT amount_paid FROM accounts'), 1500);
});
test('historical duplicate references are fenced without silently rewriting history', async () => {
  const f = fixture({ legacy: true }); const replay = await payment(f, 'paystack:old');
  assert.equal(replay.paymentId, 'old1');
  assert.equal(scalar(f, 'SELECT count(*) FROM payments'), 2);
  assert.equal(scalar(f, 'SELECT amount_paid FROM accounts'), 3000);
});
test('reference reuse with changed amount or account fails closed', async () => {
  const f = fixture(); await payment(f, 'same');
  await assert.rejects(payment(f, 'same', { amount: 1600 }), /different account or amount/);
  await assert.rejects(payment(f, 'same', { accountId: 'other' }), /different account or amount/);
});
test('invalid subunit amounts never reach the ledger', async () => {
  const f = fixture();
  for (const amount of [0, -1, 1.5, NaN, Infinity]) await assert.rejects(payment(f, 'invalid', { amount }));
  assert.equal(scalar(f, 'SELECT count(*) FROM payments'), 0);
});
test('agent down-payment submission is created once and trusted settlement confirms threshold', async () => {
  const f = fixture(); f.sql.exec("UPDATE accounts SET down_payment=3000, down_payment_status='pending'");
  await payment(f, 'cash:1', { recordedBy: 'agent', method: 'CASH' });
  await payment(f, 'cash:1', { recordedBy: 'agent', method: 'CASH' });
  assert.equal(scalar(f, 'SELECT count(*) FROM down_payment_submissions'), 1);
  await payment(f, 'paystack:2');
  assert.equal(scalar(f, 'SELECT down_payment_status FROM accounts'), 'confirmed');
  assert.equal(scalar(f, 'SELECT status FROM down_payment_submissions'), 'confirmed');
});

test('account cleanup can remove payments and their receipts without foreign-key failures', async () => {
  const f = fixture(); await payment(f, 'cleanup');
  f.sql.exec("DELETE FROM payments WHERE account_id='a'; DELETE FROM accounts WHERE id='a';");
  assert.equal(scalar(f, 'SELECT count(*) FROM payment_receipts'), 0);
});

test('simultaneous admin cash confirmations credit a submission only once', async () => {
  const f = fixture();
  f.sql.exec("UPDATE accounts SET down_payment=1500, down_payment_status='pending'; INSERT INTO down_payment_submissions (id, account_id, device_id, agent_id, amount, status, method, reference) VALUES ('sub','a','d','agent',1500,'pending','cash','receipt');");
  globalThis.paymentRouteDb = f.db;
  const routeSource = readFileSync('src/routes/api/down-payments/[id]/+server.ts', 'utf8')
    .replace("import { json } from '@sveltejs/kit';", 'const json = data => new Response(JSON.stringify(data));')
    .replace("import { getDb, errorResponse, ensureDownPaymentSchema } from '$lib/api/server';", "const getDb = () => globalThis.paymentRouteDb; const ensureDownPaymentSchema = async () => {}; const errorResponse = (error, status) => new Response(JSON.stringify({error}), {status});")
    .replace("import { logActivity } from '$lib/audit';", 'const logActivity = async () => {};')
    .replace("import { v4 as uuidv4 } from 'uuid';", "import { randomUUID as uuidv4 } from 'node:crypto';");
  const routeCompiled = ts.transpileModule(routeSource, {compilerOptions: {module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022}}).outputText;
  const { POST } = await import(`data:text/javascript;base64,${Buffer.from(routeCompiled).toString('base64')}`);
  const confirm = () => POST({locals: {dealer: {id: 'admin', role: 'SUPER_ADMIN'}}, params: {id: 'sub'},
    request: new Request('https://example.test', {method: 'POST', body: JSON.stringify({action: 'confirm'})}), platform: {}});
  const responses = await Promise.all([confirm(), confirm()]);
  assert.deepEqual(responses.map(r => r.status).sort(), [200, 409]);
  assert.equal(scalar(f, 'SELECT amount_paid FROM accounts'), 1500);
  assert.equal(scalar(f, 'SELECT count(*) FROM payments'), 1);
  assert.equal(scalar(f, 'SELECT count(*) FROM payment_receipts'), 1);
  assert.equal(scalar(f, 'SELECT status FROM down_payment_submissions'), 'confirmed');
});
