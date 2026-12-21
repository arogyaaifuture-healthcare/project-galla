-- Money spent that is not stock: rent, salaries, electricity and so on. Never deleted; a wrong entry is voided with a reason.
CREATE TABLE expenses (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  expense_date date NOT NULL,
  category text NOT NULL CHECK (length(btrim(category)) BETWEEN 1 AND 40),
  vendor text CHECK (vendor IS NULL OR length(vendor) <= 80),
  amount numeric(12,2) NOT NULL CHECK (amount > 0),
  gst_amount numeric(12,2) NOT NULL DEFAULT 0 CHECK (gst_amount >= 0 AND gst_amount <= amount),
  paid_via text NOT NULL CHECK (paid_via IN ('CASH','UPI','CARD','BANK')),
  note text CHECK (note IS NULL OR length(note) <= 200),
  bill_ref text CHECK (bill_ref IS NULL OR length(bill_ref) <= 40),
  created_by uuid NOT NULL REFERENCES users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  voided_at timestamptz,
  voided_by uuid REFERENCES users(id),
  void_reason text CHECK (void_reason IS NULL OR length(void_reason) <= 200),
  CHECK ((voided_at IS NULL) = (voided_by IS NULL))
);
CREATE INDEX expenses_outlet_date ON expenses (tenant_id, outlet_id, expense_date) WHERE voided_at IS NULL;
