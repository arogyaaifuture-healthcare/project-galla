-- S3 Ask Galla: one row per free-text question, for the daily limit and cost visibility. The question text itself is never stored.
CREATE TABLE ai_usage (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  user_id uuid NOT NULL,
  asked_at timestamptz NOT NULL,
  tool text,
  ok boolean NOT NULL,
  input_tokens int NOT NULL DEFAULT 0,
  output_tokens int NOT NULL DEFAULT 0
);
CREATE INDEX ix_ai_usage_tenant_time ON ai_usage(tenant_id, asked_at);
