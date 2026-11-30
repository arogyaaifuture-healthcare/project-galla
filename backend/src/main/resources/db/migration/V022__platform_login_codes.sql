-- One-time sign-in codes emailed to platform users (super admin / support). Only a keyed hash of the code is stored.
CREATE TABLE platform_login_codes (
  id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  platform_user_id uuid NOT NULL REFERENCES platform_users(id) ON DELETE CASCADE,
  code_hash        text NOT NULL,
  expires_at       timestamptz NOT NULL,
  attempts         int NOT NULL DEFAULT 0,
  consumed_at      timestamptz,
  created_at       timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_platform_login_codes_user ON platform_login_codes(platform_user_id, created_at DESC);
