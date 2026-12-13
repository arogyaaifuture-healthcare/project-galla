-- H7: automatic WhatsApp bill send (off by default; needs Meta credentials on the server too)
ALTER TABLE outlets ADD COLUMN whatsapp_auto_send boolean NOT NULL DEFAULT false;

CREATE TABLE whatsapp_bill_sends (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  bill_id uuid NOT NULL REFERENCES bills(id),
  phone_e164 text NOT NULL,
  params jsonb NOT NULL,                    -- the template values in order; emptied once sent (it holds the bill link)
  status text NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED','SENDING','SENT','DELIVERED','READ','FAILED')),
  attempts int NOT NULL DEFAULT 0,
  next_attempt_at timestamptz NOT NULL DEFAULT now(),
  provider_message_id text,
  last_error text,
  created_by uuid REFERENCES users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  sent_at timestamptz,
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_wbs_bill_phone ON whatsapp_bill_sends(bill_id, phone_e164) WHERE status <> 'FAILED';
CREATE UNIQUE INDEX ux_wbs_provider ON whatsapp_bill_sends(provider_message_id) WHERE provider_message_id IS NOT NULL;
CREATE INDEX ix_wbs_due ON whatsapp_bill_sends(next_attempt_at) WHERE status IN ('QUEUED','SENDING');
CREATE INDEX ix_wbs_bill ON whatsapp_bill_sends(tenant_id, bill_id);
COMMENT ON TABLE whatsapp_bill_sends IS 'H7: one automatic WhatsApp bill message per bill and number. (whatsapp_messages is the older, unused design.)';
