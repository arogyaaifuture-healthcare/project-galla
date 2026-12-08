-- Time-of-day menus: a named window (Breakfast 07:00-11:30) on chosen weekdays that decides when certain categories are served.
-- A category in no active window is served all day. Category ids are checked by the service, the same way price rules check their tables.
CREATE TABLE menu_times (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id    uuid NOT NULL REFERENCES tenants(id),
  outlet_id    uuid NOT NULL REFERENCES outlets(id),
  name         text NOT NULL CHECK (length(btrim(name)) > 0),
  weekdays     smallint[] NOT NULL DEFAULT '{1,2,3,4,5,6,7}'      -- ISO: 1 = Monday .. 7 = Sunday; the weekday on which the window STARTS
               CHECK (cardinality(weekdays) >= 1 AND weekdays <@ ARRAY[1,2,3,4,5,6,7]::smallint[]),
  start_time   time NOT NULL,
  end_time     time NOT NULL,                                      -- end < start crosses midnight; end = start is invalid
  category_ids uuid[] NOT NULL CHECK (cardinality(category_ids) >= 1),
  active       boolean NOT NULL DEFAULT true,
  created_at   timestamptz NOT NULL DEFAULT now(),
  updated_at   timestamptz NOT NULL DEFAULT now(),
  CHECK (start_time <> end_time)
);
CREATE UNIQUE INDEX ux_menu_times_name ON menu_times(outlet_id, lower(name));
CREATE INDEX ix_menu_times_outlet ON menu_times(outlet_id) WHERE active;
