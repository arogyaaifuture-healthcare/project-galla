-- Customer feedback (rating per bill + Google review link) and own-link auto-accept.
-- A customer's rating of a visit, given from the bill page. One per bill. Low ratings stay private to the owner; the optional review link is only shown to happy customers.
CREATE TABLE customer_feedback (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  bill_id uuid NOT NULL UNIQUE REFERENCES bills(id),
  rating smallint NOT NULL CHECK (rating BETWEEN 1 AND 5),
  comment text CHECK (comment IS NULL OR length(comment) <= 1000),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_customer_feedback_outlet ON customer_feedback(outlet_id, created_at DESC);
ALTER TABLE outlets ADD COLUMN google_review_url text CHECK (google_review_url IS NULL OR length(google_review_url) <= 500);

-- Own ordering link: accept customers' orders automatically (off unless the owner turns it on).
ALTER TABLE ordering_pages ADD COLUMN auto_accept boolean NOT NULL DEFAULT false;
