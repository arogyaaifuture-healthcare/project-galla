-- Owner alerts gain two kinds: one person voiding many bills in an hour, and a Zomato/Swiggy-style order nobody has answered for a few minutes.
ALTER TABLE owner_alert_log DROP CONSTRAINT IF EXISTS owner_alert_log_kind_check;
ALTER TABLE owner_alert_log ADD CONSTRAINT owner_alert_log_kind_check CHECK (kind IN ('DIGEST','VOID','DISCOUNT','REFUND','CASH','CAP','OWN_WAIT','REPEAT_VOID','ONLINE_WAIT'));
