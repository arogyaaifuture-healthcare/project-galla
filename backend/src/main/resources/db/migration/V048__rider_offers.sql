-- Rider offers: a ready delivery can be offered to one free rider at a time. The rider accepts or declines (or the time runs out) and it goes to the next free rider.
-- Off unless the owner turns it on for the outlet, so existing outlets keep working exactly as before (staff pick the rider, or auto-assign on Ready).
ALTER TABLE outlets ADD COLUMN rider_offers_enabled boolean NOT NULL DEFAULT false;
ALTER TABLE outlets ADD COLUMN rider_offer_seconds int NOT NULL DEFAULT 60 CHECK (rider_offer_seconds BETWEEN 15 AND 300);

CREATE TABLE delivery_offers (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  outlet_id uuid NOT NULL REFERENCES outlets(id),
  delivery_id uuid NOT NULL REFERENCES deliveries(id) ON DELETE CASCADE,
  rider_id uuid NOT NULL REFERENCES riders(id),
  offered_at timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL,
  answered_at timestamptz,
  outcome text NOT NULL DEFAULT 'OFFERED' CHECK (outcome IN ('OFFERED','ACCEPTED','DECLINED','EXPIRED','CANCELLED'))
);
-- at most one open offer per delivery and per rider, so two riders can never be asked for the same delivery and a rider is never asked for two at once
CREATE UNIQUE INDEX ux_delivery_offers_open_delivery ON delivery_offers(delivery_id) WHERE outcome = 'OFFERED';
CREATE UNIQUE INDEX ux_delivery_offers_open_rider ON delivery_offers(rider_id) WHERE outcome = 'OFFERED';
CREATE INDEX ix_delivery_offers_delivery ON delivery_offers(delivery_id);
CREATE INDEX ix_delivery_offers_outlet_open ON delivery_offers(outlet_id) WHERE outcome = 'OFFERED';
CREATE INDEX IF NOT EXISTS ix_deliveries_rider ON deliveries(rider_id, assigned_at DESC);
