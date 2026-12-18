-- Central menu: when an outlet edits a copy published from the master outlet, remember which fields it changed
-- so a later publish skips them. The publisher sets galla.publishing=on for its own transaction and is not counted.

CREATE FUNCTION menu_items_track_overrides() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE f text[] := NEW.overridden_fields;
BEGIN
  IF OLD.source_item_id IS NULL OR coalesce(current_setting('galla.publishing', true), '') = 'on' THEN
    RETURN NEW;
  END IF;
  IF NEW.name IS DISTINCT FROM OLD.name AND NOT 'name' = ANY(f) THEN f := array_append(f, 'name'); END IF;
  IF NEW.base_price IS DISTINCT FROM OLD.base_price AND NOT 'base_price' = ANY(f) THEN f := array_append(f, 'base_price'); END IF;
  IF NEW.tax_profile_id IS DISTINCT FROM OLD.tax_profile_id AND NOT 'tax_profile_id' = ANY(f) THEN f := array_append(f, 'tax_profile_id'); END IF;
  IF NEW.station_id IS DISTINCT FROM OLD.station_id AND NOT 'station_id' = ANY(f) THEN f := array_append(f, 'station_id'); END IF;
  IF NEW.available IS DISTINCT FROM OLD.available AND NOT 'available' = ANY(f) THEN f := array_append(f, 'available'); END IF;
  IF NEW.description IS DISTINCT FROM OLD.description AND NOT 'description' = ANY(f) THEN f := array_append(f, 'description'); END IF;
  IF NEW.packaging_charge IS DISTINCT FROM OLD.packaging_charge AND NOT 'packaging_charge' = ANY(f) THEN f := array_append(f, 'packaging_charge'); END IF;
  NEW.overridden_fields := f;
  RETURN NEW;
END $$;

CREATE TRIGGER trg_menu_items_track_overrides BEFORE UPDATE ON menu_items
  FOR EACH ROW EXECUTE FUNCTION menu_items_track_overrides();

CREATE FUNCTION item_variants_track_overrides() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF coalesce(current_setting('galla.publishing', true), '') = 'on' THEN RETURN NEW; END IF;
  UPDATE menu_items SET overridden_fields = array_append(overridden_fields, 'variants')
   WHERE id = NEW.menu_item_id AND source_item_id IS NOT NULL AND NOT 'variants' = ANY(overridden_fields);
  RETURN NEW;
END $$;

CREATE TRIGGER trg_item_variants_track_overrides AFTER INSERT OR UPDATE ON item_variants
  FOR EACH ROW EXECUTE FUNCTION item_variants_track_overrides();
