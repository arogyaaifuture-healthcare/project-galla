-- A removed (inactive) menu category must not keep its name, otherwise the owner cannot add a new category with the same name.
ALTER TABLE menu_categories DROP CONSTRAINT IF EXISTS menu_categories_outlet_id_name_key;
CREATE UNIQUE INDEX IF NOT EXISTS ux_menu_categories_outlet_name ON menu_categories (outlet_id, name) WHERE active;
