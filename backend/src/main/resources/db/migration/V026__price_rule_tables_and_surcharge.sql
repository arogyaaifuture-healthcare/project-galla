-- Price rules can be limited to some tables or areas, and can add a percent as well as take one off (plan 25.5).
-- No table or area chosen means the rule applies everywhere, as before. A rule limited to tables only makes sense for dine-in orders.
ALTER TABLE price_rules
  ADD COLUMN table_ids uuid[] NOT NULL DEFAULT '{}',
  ADD COLUMN area_ids uuid[] NOT NULL DEFAULT '{}',
  ADD COLUMN percent_more numeric(5,2) CHECK (percent_more IS NULL OR (percent_more > 0 AND percent_more <= 100));

-- The action checks from V013 were unnamed, so find them by what they test.
DO $$
DECLARE c record;
BEGIN
  FOR c IN SELECT conname FROM pg_constraint
           WHERE conrelid = 'price_rules'::regclass AND contype = 'c' AND pg_get_constraintdef(oid) LIKE '%action%'
  LOOP
    EXECUTE format('ALTER TABLE price_rules DROP CONSTRAINT %I', c.conname);
  END LOOP;
END $$;

ALTER TABLE price_rules
  ADD CONSTRAINT price_rules_action_check CHECK (action IN ('PRICE_OVERRIDE','PERCENT_OFF','PERCENT_MORE')),
  ADD CONSTRAINT price_rules_action_amount_check CHECK (
        (action = 'PRICE_OVERRIDE' AND price IS NOT NULL AND percent_off IS NULL AND percent_more IS NULL)
     OR (action = 'PERCENT_OFF'    AND percent_off IS NOT NULL AND price IS NULL AND percent_more IS NULL)
     OR (action = 'PERCENT_MORE'   AND percent_more IS NOT NULL AND price IS NULL AND percent_off IS NULL)),
  ADD CONSTRAINT price_rules_category_percent_check CHECK (scope_type <> 'CATEGORY' OR action IN ('PERCENT_OFF','PERCENT_MORE')),
  ADD CONSTRAINT price_rules_tables_dine_in_check CHECK ((cardinality(table_ids) = 0 AND cardinality(area_ids) = 0) OR order_types = ARRAY['DINE_IN']::text[]);
