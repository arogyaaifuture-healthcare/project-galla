-- Day close: remember reopen history and who forced a close with orders still open.
ALTER TABLE day_closings
  ADD COLUMN reopen_count int NOT NULL DEFAULT 0 CHECK (reopen_count >= 0),
  ADD COLUMN last_reopen_reason text,
  ADD COLUMN last_reopened_at timestamptz,
  ADD COLUMN last_reopened_by uuid REFERENCES users(id),
  ADD COLUMN forced boolean NOT NULL DEFAULT false;
CREATE INDEX ix_day_closings_outlet_date ON day_closings(outlet_id, business_date DESC);
