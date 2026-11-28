-- 2FA for platform users: replay protection for one-time codes and single-use recovery codes.
ALTER TABLE platform_users ADD COLUMN totp_last_step bigint;
CREATE TABLE platform_recovery_codes (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  platform_user_id uuid NOT NULL REFERENCES platform_users(id) ON DELETE CASCADE,
  code_hash text NOT NULL,                        -- SHA-256 of the normalised code; the code itself is shown once
  used_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (platform_user_id, code_hash)
);
