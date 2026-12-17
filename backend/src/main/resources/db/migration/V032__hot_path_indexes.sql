-- Indexes for the queries every counter runs every few seconds, and for reports. Found by reading the SQL against V001..V031.
-- IF NOT EXISTS so it is safe to re-run. No data or column changes.

-- Orders list (newest first, per outlet, optional status) and the reports/day-close date range filters.
CREATE INDEX IF NOT EXISTS ix_orders_outlet_created ON orders(outlet_id, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_orders_outlet_date ON orders(outlet_id, business_date);

-- Opening any order reads its KOTs by order_id (there was no index on it), and the kitchen board reads the SENT KOTs of an outlet.
CREATE INDEX IF NOT EXISTS ix_kots_order ON kots(order_id);
CREATE INDEX IF NOT EXISTS ix_kots_outlet_sent ON kots(outlet_id, created_at) WHERE status = 'SENT';

-- Activity log "recent" reads the newest rows of one restaurant.
CREATE INDEX IF NOT EXISTS ix_audit_tenant_recent ON audit_logs(tenant_id, id DESC);
