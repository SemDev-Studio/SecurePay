-- READ ONLY. Export these results alongside a production database backup.
-- Reconcile with Paystack settlements before changing balances or device policy.
SELECT trim(reference) AS reference, count(*) AS ledger_entries,
       count(DISTINCT account_id) AS accounts, count(DISTINCT amount) AS amounts,
       sum(amount) AS ledger_total_pesewas, min(created_at) AS first_seen,
       max(created_at) AS last_seen, group_concat(id) AS payment_ids
FROM payments WHERE trim(COALESCE(reference, '')) != ''
GROUP BY trim(reference) HAVING count(*) > 1
ORDER BY ledger_entries DESC;

SELECT a.id AS account_id, a.amount_paid AS stored_paid_pesewas,
       COALESCE(sum(p.amount), 0) AS ledger_paid_pesewas,
       a.next_payment_due, a.release_approved, a.down_payment_status
FROM accounts a LEFT JOIN payments p ON p.account_id = a.id
GROUP BY a.id HAVING a.amount_paid != COALESCE(sum(p.amount), 0);

-- References whose audit linkage disagrees with their canonical receipt.
SELECT pt.reference, pt.account_id, pt.payment_id AS linked_payment,
       pr.payment_id AS canonical_payment, pr.account_id AS credited_account,
       pr.amount AS credited_pesewas, pt.amount AS expected_pesewas
FROM paystack_transactions pt JOIN payment_receipts pr
  ON pr.reference = 'paystack:' || pt.reference
WHERE pt.payment_id IS NULL OR pt.payment_id != pr.payment_id
   OR pt.account_id != pr.account_id OR pt.amount != pr.amount;
