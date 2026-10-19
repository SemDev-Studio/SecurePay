# Issue 12: payment integrity and usable payment screens

## Root causes established from source

Every Paystack settlement path (webhook, dealer verification, customer device verification, public checkout verification/OTP, USSD and reconciliation sweep) calls `applyPayment`. Each caller checked `paystack_transactions.payment_id`, then inserted a randomly identified ledger payment, then linked the transaction in a separate database operation. Two requests can both see an unlinked transaction and credit it. A crash between credit and linking has the same effect on retry. The exact repeated reference/amount/time reported in issue 12 is consistent with this race; production data has not been accessed.

`applyPayment` also read an account and later overwrote its balance/due date. Distinct payments could lose a credit or a due-date extension. Retries after payoff were rejected before duplicate detection. Down-payment confirmation had its own pending-state race, outside the shared helper. Paystack webhook validation incorrectly used SHA-256 rather than Paystack's HMAC-SHA512, making legitimate webhooks fail and increasing reliance on polling/reconciliation.

## Changes

- Durable reference receipts commit atomically with ledger, balance, due date, down-payment state and release approval. All existing Paystack callers inherit this protection. Receipt replay checks account/amount and returns the original payment before balance validation.
- A transactional CHECK guard detects stale account snapshots and rolls the entire batch back. Bounded retries recompute financial state. Distinct simultaneous settlements cannot overwrite each other or exceed the remaining balance.
- Down-payment confirm/reject obtains a pending-state guard in the same transaction; cash confirmations use submission-specific references and receipts.
- Notification failure after commit no longer makes payment application report failure. Replays do not repeat payment notifications. These notifications remain best effort, not an exactly-once delivery system.
- Server verification rejects mismatched references, invalid subunit amounts and non-GHS successful settlements. Webhooks use HMAC-SHA512.
- Shared dashboard headers, dialogs, buttons, cards, chart legends and notification menus handle narrow widths. Ledger search filters real records; long references wrap; the inert Export button was removed. Native payment cards and repayment metadata use bounded or stacked layouts, payment controls can grow with text, and the agent MoMo dialog respects keyboard/system insets. Full references remain available.
- The attached `issue-12-ci-workflows.patch` gates R2 publication to main and adds an explicit CI regression step. The GitHub connector rejected workflow-directory changes (HTTP 404), so apply this patch before opening a PR or running the APK workflow: the existing workflow publishes R2 manifests even for PR builds.

## Deployment and existing duplicates

1. Take a database backup and export the read-only `manual-migrations/audit_duplicate_payments.sql` results (the third query needs the new migration). Do not run application code against an unmigrated database.
2. Apply `migrations/20261019_payment_integrity.sql` before deploying this application. Existing reference-bearing rows seed canonical receipts deterministically. Existing duplicates, account balances and device policies are deliberately preserved for review. The migration does not delete financial evidence.
3. Deploy the application and run the audit again. Compare duplicate references with actual Paystack settlements. Repeated references involving different amounts/accounts require individual investigation. Manual cash references may legitimately have been reused in historical data.
4. For each verified duplicate, review the canonical payment and all references to duplicate IDs, archive the complete original records and account state, then repair links and the ledger in one reviewed transaction. Recompute the account from verified payments and enrollment/down-payment records. Do not simply subtract every duplicate from `amount_paid`: the old lost-update race means some duplicate rows may never have increased the stored balance.
5. Review due dates, down-payment confirmation, release approval and already released devices individually. A false payoff may already have released a phone; changing a database balance cannot reverse that action. Do not automatically relock customer devices as part of bookkeeping repair.
6. Exercise MoMo approval with simultaneous polling/webhook/sync, a replay after final payoff, and cash confirmation on staging. Verify at 320/360px and at large Android font sizes on physical devices before production rollout.

This patch prevents further reference-based duplicate crediting. It does not claim to repair production financial history or restore devices already released. Manual payments without a reference are independent collections; callers should retain a stable reference across network retries.

## Validation

The dashboard check script runs regression tests against the actual TypeScript payment function with a SQLite adapter matching D1's transactional batch behavior, followed by Svelte/TypeScript checking and production build. Cases cover competing delivery paths, distinct concurrent credits, payoff replay, competing final payments, rollback/retry, legacy duplicates, reference collisions, invalid amounts and down-payment confirmation. Android debug compilation is performed only in GitHub Actions through the dashboard check script; the postcheck runner exits without compiling on local machines. The branch uses a `[skip ci]` commit to suppress the unsafe automatic APK publication workflow, and dashboard CI is dispatched manually on that exact commit. Release APK publication still requires applying the reviewed workflow patch. No app build or compilation was run locally.
