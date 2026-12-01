-- Manager override: PIN lockout counters and single-use approval tokens (plan 6, 14: 120 s, bound to requester + outlet).
ALTER TABLE users
  ADD COLUMN pin_failed_attempts int NOT NULL DEFAULT 0,
  ADD COLUMN pin_locked_until timestamptz;

CREATE TABLE override_tokens (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  requested_by uuid NOT NULL REFERENCES users(id),
  approver_id uuid NOT NULL REFERENCES users(id),
  token_hash text NOT NULL UNIQUE,            -- SHA-256 of the token; the token itself is shown once
  expires_at timestamptz NOT NULL,
  used_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_override_tokens_expiry ON override_tokens(expires_at);
