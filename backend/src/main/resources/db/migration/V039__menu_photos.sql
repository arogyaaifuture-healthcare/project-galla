-- One small picture per dish, kept in the database (the app shrinks it to about 600 px before sending, so rows stay well under 400 KB).
CREATE TABLE menu_item_photos (
  item_id uuid PRIMARY KEY REFERENCES menu_items(id) ON DELETE CASCADE,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  content_type text NOT NULL CHECK (content_type IN ('image/jpeg','image/png','image/webp')),
  data bytea NOT NULL CHECK (octet_length(data) BETWEEN 100 AND 400000),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_menu_item_photos_tenant ON menu_item_photos(tenant_id);
