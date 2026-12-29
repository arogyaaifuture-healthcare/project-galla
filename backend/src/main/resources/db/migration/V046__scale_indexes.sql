-- Indexes for scale (10,000+ restaurants). Found by listing every foreign key without an index and keeping only the ones the code looks up by.
-- Child rows are loaded by their parent's id all the time (a dish's sizes, a bill line's taxes, an order's modifiers); without these each lookup scans the whole table.
CREATE INDEX IF NOT EXISTS ix_item_variants_item ON item_variants (menu_item_id);
CREATE INDEX IF NOT EXISTS ix_modifiers_group ON modifiers (group_id);
CREATE INDEX IF NOT EXISTS ix_item_modifier_groups_group ON item_modifier_groups (group_id);
CREATE INDEX IF NOT EXISTS ix_menu_items_category ON menu_items (category_id);
CREATE INDEX IF NOT EXISTS ix_order_item_modifiers_item ON order_item_modifiers (order_item_id);
CREATE INDEX IF NOT EXISTS ix_order_items_menu_item ON order_items (menu_item_id);
CREATE INDEX IF NOT EXISTS ix_order_items_variant ON order_items (variant_id) WHERE variant_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_bill_line_taxes_line ON bill_line_taxes (bill_line_id);
CREATE INDEX IF NOT EXISTS ix_credit_note_lines_note ON credit_note_lines (credit_note_id);
CREATE INDEX IF NOT EXISTS ix_credit_note_line_taxes_line ON credit_note_line_taxes (credit_note_line_id);
CREATE INDEX IF NOT EXISTS ix_customer_addresses_customer ON customer_addresses (customer_id);
CREATE INDEX IF NOT EXISTS ix_customer_ledger_customer ON customer_ledger (customer_id);
CREATE INDEX IF NOT EXISTS ix_customer_ledger_bill ON customer_ledger (bill_id) WHERE bill_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_orders_customer ON orders (customer_id) WHERE customer_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_payments_customer ON payments (customer_id) WHERE customer_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_deliveries_rider ON deliveries (rider_id) WHERE rider_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_delivery_status_history_delivery ON delivery_status_history (delivery_id);
CREATE INDEX IF NOT EXISTS ix_rider_locations_rider ON rider_locations (rider_id);
CREATE INDEX IF NOT EXISTS ix_riders_user ON riders (user_id) WHERE user_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_dining_tables_area ON dining_tables (area_id) WHERE area_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_kots_station ON kots (station_id) WHERE station_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_recipes_menu_item ON recipes (menu_item_id) WHERE menu_item_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_recipes_variant ON recipes (variant_id) WHERE variant_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_recipe_lines_stock_item ON recipe_lines (stock_item_id);
CREATE INDEX IF NOT EXISTS ix_stock_levels_item ON stock_levels (stock_item_id);
CREATE INDEX IF NOT EXISTS ix_stock_movements_item ON stock_movements (stock_item_id);
CREATE INDEX IF NOT EXISTS ix_stock_adjustments_item ON stock_adjustments (stock_item_id);
CREATE INDEX IF NOT EXISTS ix_stock_count_lines_item ON stock_count_lines (stock_item_id);
CREATE INDEX IF NOT EXISTS ix_goods_receipt_lines_item ON goods_receipt_lines (stock_item_id);
CREATE INDEX IF NOT EXISTS ix_purchase_order_lines_item ON purchase_order_lines (stock_item_id);
CREATE INDEX IF NOT EXISTS ix_guest_orders_order ON guest_orders (order_id) WHERE order_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_own_site_orders_order ON own_site_orders (order_id) WHERE order_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_external_item_mappings_item ON external_item_mappings (menu_item_id) WHERE menu_item_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_price_rules_item ON price_rules (menu_item_id) WHERE menu_item_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_combo_components_item ON combo_components (component_item_id) WHERE component_item_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_coupon_redemptions_customer ON coupon_redemptions (customer_id) WHERE customer_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_push_subscriptions_user ON push_subscriptions (user_id);
CREATE INDEX IF NOT EXISTS ix_user_outlets_outlet ON user_outlets (outlet_id);
CREATE INDEX IF NOT EXISTS ix_users_tenant ON users (tenant_id);
-- Background jobs that look at "what happened in the last few minutes" across every restaurant (owner alerts run every minute):
-- without a time index each run reads the whole table.
CREATE INDEX IF NOT EXISTS ix_bills_voided_at ON bills (voided_at) WHERE status = 'VOID';
CREATE INDEX IF NOT EXISTS ix_bills_generated_at ON bills (generated_at);
CREATE INDEX IF NOT EXISTS ix_credit_notes_created_at ON credit_notes (created_at);
CREATE INDEX IF NOT EXISTS ix_cashier_shifts_closed_at ON cashier_shifts (closed_at) WHERE status = 'CLOSED';
