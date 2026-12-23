-- Food-safety record-keeping: a daily checklist (tick or temperature), what staff logged, and documents that expire (licence, pest control...).
-- It keeps records for the owner and for inspections. It is not an FSSAI certificate.
CREATE TABLE compliance_tasks (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  name text NOT NULL CHECK (length(name) BETWEEN 1 AND 120),
  kind text NOT NULL CHECK (kind IN ('CHECK','TEMP')),
  min_temp numeric(5,1),
  max_temp numeric(5,1),
  active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (kind = 'CHECK' OR (min_temp IS NOT NULL AND max_temp IS NOT NULL AND min_temp <= max_temp))
);
CREATE INDEX ix_compliance_tasks_outlet ON compliance_tasks(outlet_id, active);

CREATE TABLE compliance_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  task_id uuid NOT NULL REFERENCES compliance_tasks(id),
  log_date date NOT NULL,
  done boolean NOT NULL,
  value numeric(5,1),
  out_of_range boolean NOT NULL DEFAULT false,
  note text CHECK (note IS NULL OR length(note) <= 500),
  user_id uuid REFERENCES users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_compliance_logs_outlet_date ON compliance_logs(outlet_id, log_date DESC);

CREATE TABLE compliance_documents (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  name text NOT NULL CHECK (length(name) BETWEEN 1 AND 120),
  number text CHECK (number IS NULL OR length(number) <= 60),
  expires_on date NOT NULL,
  active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_compliance_documents_outlet ON compliance_documents(outlet_id, active, expires_on);
