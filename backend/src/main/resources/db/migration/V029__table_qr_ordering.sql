-- Customer QR on the table: a long random code per table, an outlet switch, and the orders guests send before staff accept them.
ALTER TABLE dining_tables ADD COLUMN qr_token text;
CREATE UNIQUE INDEX ux_dining_tables_qr_token ON dining_tables(qr_token) WHERE qr_token IS NOT NULL;
ALTER TABLE outlets ADD COLUMN qr_ordering_mode text NOT NULL DEFAULT 'OFF' CHECK (qr_ordering_mode IN ('OFF','APPROVE','AUTO'));

CREATE TABLE guest_orders (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id     uuid NOT NULL REFERENCES tenants(id),
  outlet_id     uuid NOT NULL REFERENCES outlets(id),
  table_id      uuid NOT NULL REFERENCES dining_tables(id),
  status        text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','ACCEPTED','AUTO_ACCEPTED','REJECTED')),
  guest_name    text CHECK (guest_name IS NULL OR length(guest_name) <= 60),
  note          text CHECK (note IS NULL OR length(note) <= 200),
  lines         jsonb NOT NULL CHECK (jsonb_typeof(lines) = 'array' AND jsonb_array_length(lines) BETWEEN 1 AND 20),
  order_id      uuid REFERENCES orders(id),
  decided_by    uuid REFERENCES users(id),
  decided_at    timestamptz,
  reject_reason text CHECK (reject_reason IS NULL OR length(reject_reason) <= 200),
  created_at    timestamptz NOT NULL DEFAULT now(),
  CHECK ((status = 'PENDING') = (decided_at IS NULL)),
  CHECK (status NOT IN ('ACCEPTED','AUTO_ACCEPTED') OR order_id IS NOT NULL)
);
CREATE INDEX ix_guest_orders_pending ON guest_orders(outlet_id, created_at) WHERE status = 'PENDING';
CREATE INDEX ix_guest_orders_table ON guest_orders(table_id, created_at DESC);
