-- S2 accounting exports: the ledger names an accountant maps once for the Tally file.
CREATE TABLE accounting_settings (
  tenant_id uuid PRIMARY KEY REFERENCES tenants(id),
  company_name text NOT NULL DEFAULT '',
  ledgers jsonb NOT NULL DEFAULT '{}'::jsonb,
  updated_by uuid REFERENCES users(id),
  updated_at timestamptz NOT NULL DEFAULT now()
);
