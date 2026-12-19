-- S1 owner digest and alerts (docs/GROWTH_PLAN.md section 2). Everything is off until an owner switches it on.
CREATE TABLE owner_alert_settings (
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  alerts_enabled boolean NOT NULL DEFAULT false,            -- master switch for this outlet
  digest_enabled boolean NOT NULL DEFAULT false,
  digest_hour smallint NOT NULL DEFAULT 23 CHECK (digest_hour BETWEEN 0 AND 23),
  void_enabled boolean NOT NULL DEFAULT true,
  void_amount numeric(12,2) NOT NULL DEFAULT 500 CHECK (void_amount >= 0),
  discount_enabled boolean NOT NULL DEFAULT true,
  discount_percent numeric(5,2) NOT NULL DEFAULT 25 CHECK (discount_percent > 0 AND discount_percent <= 100),
  refund_enabled boolean NOT NULL DEFAULT true,
  refund_amount numeric(12,2) NOT NULL DEFAULT 500 CHECK (refund_amount >= 0),
  cash_enabled boolean NOT NULL DEFAULT true,
  cash_difference numeric(12,2) NOT NULL DEFAULT 100 CHECK (cash_difference >= 0),
  updated_by uuid REFERENCES users(id),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_id, outlet_id)
);

CREATE TABLE owner_alert_recipients (
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  user_id uuid NOT NULL REFERENCES users(id),
  email_on boolean NOT NULL DEFAULT true,
  whatsapp_on boolean NOT NULL DEFAULT false,
  whatsapp_consent_at timestamptz,                          -- the person ticked the consent box; WhatsApp is never used without it
  whatsapp_phone text,                                      -- E.164
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_id, user_id),
  CHECK (NOT whatsapp_on OR (whatsapp_consent_at IS NOT NULL AND whatsapp_phone IS NOT NULL))
);

CREATE TABLE owner_alert_log (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid REFERENCES outlets(id),
  kind text NOT NULL CHECK (kind IN ('DIGEST','VOID','DISCOUNT','REFUND','CASH','CAP')),
  dedupe_key text NOT NULL UNIQUE,                          -- one event, one alert, even with two servers
  summary text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_owner_alert_log_tenant ON owner_alert_log(tenant_id, created_at DESC);

CREATE TABLE owner_alert_sends (                            -- WhatsApp messages waiting to go (email uses notification_outbox)
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  user_id uuid NOT NULL REFERENCES users(id),
  kind text NOT NULL CHECK (kind IN ('DIGEST','ALERT','TEST')),
  phone text NOT NULL,
  params jsonb NOT NULL,
  dedupe_key text NOT NULL UNIQUE,
  status text NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED','SENDING','SENT','FAILED')),
  attempts int NOT NULL DEFAULT 0,
  next_attempt_at timestamptz NOT NULL DEFAULT now(),
  provider_id text,
  last_error text,
  created_at timestamptz NOT NULL DEFAULT now(),
  sent_at timestamptz
);
CREATE INDEX ix_owner_alert_sends_due ON owner_alert_sends(next_attempt_at) WHERE status IN ('QUEUED','SENDING');
