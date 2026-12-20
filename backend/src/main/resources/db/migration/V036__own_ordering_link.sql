-- S4 own ordering link (docs/GROWTH_PLAN.md section 5). Off until an owner switches it on. Orders wait for staff to accept.
CREATE TABLE ordering_pages (
  outlet_id uuid PRIMARY KEY REFERENCES outlets(id),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  slug text NOT NULL UNIQUE CHECK (slug ~ '^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$'),
  enabled boolean NOT NULL DEFAULT false,
  accepts_takeaway boolean NOT NULL DEFAULT true,
  accepts_delivery boolean NOT NULL DEFAULT false,
  min_order numeric(12,2) NOT NULL DEFAULT 0 CHECK (min_order >= 0),
  prep_minutes int NOT NULL DEFAULT 30 CHECK (prep_minutes BETWEEN 5 AND 240),
  open_from time,
  open_to time,
  paused boolean NOT NULL DEFAULT false,
  message text CHECK (message IS NULL OR length(message) <= 200),
  updated_by uuid REFERENCES users(id),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK ((open_from IS NULL) = (open_to IS NULL))
);

CREATE TABLE own_site_orders (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  status text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','ACCEPTED','REJECTED')),
  order_type text NOT NULL CHECK (order_type IN ('TAKEAWAY','DELIVERY')),
  customer_name text NOT NULL CHECK (length(customer_name) BETWEEN 1 AND 60),
  customer_phone text NOT NULL CHECK (customer_phone ~ '^[6-9][0-9]{9}$'),
  address text CHECK (address IS NULL OR length(address) <= 300),
  note text CHECK (note IS NULL OR length(note) <= 200),
  lines jsonb NOT NULL CHECK (jsonb_typeof(lines) = 'array' AND jsonb_array_length(lines) BETWEEN 1 AND 20),
  estimate numeric(12,2) NOT NULL DEFAULT 0,
  idem_key text CHECK (idem_key IS NULL OR length(idem_key) <= 64),
  order_id uuid REFERENCES orders(id),
  decided_by uuid REFERENCES users(id),
  decided_at timestamptz,
  reject_reason text CHECK (reject_reason IS NULL OR length(reject_reason) <= 200),
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK ((status = 'PENDING') = (decided_at IS NULL)),
  CHECK (status <> 'ACCEPTED' OR order_id IS NOT NULL),
  CHECK (order_type <> 'DELIVERY' OR address IS NOT NULL)
);
CREATE INDEX ix_own_site_orders_pending ON own_site_orders(outlet_id, created_at) WHERE status = 'PENDING';
CREATE UNIQUE INDEX ux_own_site_orders_key ON own_site_orders(outlet_id, idem_key) WHERE idem_key IS NOT NULL;

-- Orders made through the link are stamped OWN_SITE (the existing check only knows DIRECT, PHONE, PARTNER).
DO $$
DECLARE c text;
BEGIN
  FOR c IN SELECT conname FROM pg_constraint WHERE conrelid = 'orders'::regclass AND contype = 'c'
           AND pg_get_constraintdef(oid) LIKE '%order_source%' AND pg_get_constraintdef(oid) NOT LIKE '%partner_name%'
  LOOP EXECUTE format('ALTER TABLE orders DROP CONSTRAINT %I', c); END LOOP;
END $$;
ALTER TABLE orders ADD CONSTRAINT orders_order_source_check CHECK (order_source IN ('DIRECT','PHONE','PARTNER','OWN_SITE'));
