-- V042: restaurants can allow their Galla feedback to be shown on the home page; platform staff approve each one first.
ALTER TABLE feedback ADD COLUMN show_publicly boolean NOT NULL DEFAULT false;
ALTER TABLE feedback ADD COLUMN approved boolean NOT NULL DEFAULT false;
CREATE INDEX ix_feedback_public ON feedback(created_at DESC) WHERE show_publicly AND approved;
