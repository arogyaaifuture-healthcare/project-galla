-- Batches of stock with an expiry date, so the stock keeper sees what must be used or thrown first.
CREATE TABLE stock_expiry_lots (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  stock_item_id uuid NOT NULL REFERENCES stock_items(id),
  quantity numeric(14,4) NOT NULL CHECK (quantity > 0),
  expires_on date NOT NULL,
  note text CHECK (note IS NULL OR length(note) <= 200),
  status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','USED','THROWN')),
  created_by uuid REFERENCES users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  closed_at timestamptz
);
CREATE INDEX stock_expiry_lots_open ON stock_expiry_lots (tenant_id, outlet_id, expires_on) WHERE status = 'ACTIVE';
