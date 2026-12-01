-- V024 — restaurants can ask for an account and wait for the super admin's approval; plans gain a quarterly price.

-- Drop whatever CHECK constraints guard these columns (their generated names are not relied on) and add the wider ones.
DO $$
DECLARE r record;
BEGIN
  FOR r IN
    SELECT c.conrelid::regclass AS tbl, c.conname FROM pg_constraint c
    WHERE c.contype = 'c' AND (
      (c.conrelid = 'tenants'::regclass AND pg_get_constraintdef(c.oid) LIKE '%status%ACTIVE%SUSPENDED%')
      OR (c.conrelid = 'subscriptions'::regclass AND pg_get_constraintdef(c.oid) LIKE '%billing_cycle%MONTHLY%')
      OR (c.conrelid = 'subscription_invoices'::regclass AND pg_get_constraintdef(c.oid) LIKE '%billing_cycle%MONTHLY%'))
  LOOP
    EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', r.tbl, r.conname);
  END LOOP;
END $$;

ALTER TABLE tenants ADD CONSTRAINT tenants_status_check CHECK (status IN ('ACTIVE','SUSPENDED','PENDING_APPROVAL','REJECTED'));
ALTER TABLE tenants ADD COLUMN decided_at timestamptz, ADD COLUMN decision_note text;
ALTER TABLE subscriptions ADD CONSTRAINT subscriptions_billing_cycle_check CHECK (billing_cycle IN ('MONTHLY','QUARTERLY','YEARLY')),
  ADD CONSTRAINT subscriptions_pending_cycle_check CHECK (pending_billing_cycle IN ('MONTHLY','QUARTERLY','YEARLY'));
ALTER TABLE subscription_invoices ADD CONSTRAINT subscription_invoices_billing_cycle_check CHECK (billing_cycle IN ('MONTHLY','QUARTERLY','YEARLY'));

ALTER TABLE plans ADD COLUMN price_quarterly numeric(12,2) NOT NULL DEFAULT 0 CHECK (price_quarterly >= 0);

-- Starting prices for the default plan, only while the super admin has not set any yet (editable under Plans).
UPDATE plans SET price_monthly = 1000, price_quarterly = 2500, price_yearly = 4999 WHERE code = 'STANDARD' AND price_monthly = 0 AND price_yearly = 0;

