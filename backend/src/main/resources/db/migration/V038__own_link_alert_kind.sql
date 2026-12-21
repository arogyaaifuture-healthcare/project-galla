-- Owner alerts gain one kind: an own-link order that nobody has accepted for a few minutes (the guest is waiting).
DO $$
DECLARE c text;
BEGIN
  FOR c IN SELECT conname FROM pg_constraint WHERE conrelid = 'owner_alert_log'::regclass AND contype = 'c'
           AND pg_get_constraintdef(oid) LIKE '%DIGEST%' AND pg_get_constraintdef(oid) LIKE '%CAP%' AND pg_get_constraintdef(oid) NOT LIKE '%ALERT%'
  LOOP EXECUTE format('ALTER TABLE owner_alert_log DROP CONSTRAINT %I', c); END LOOP;
END $$;
ALTER TABLE owner_alert_log ADD CONSTRAINT owner_alert_log_kind_check CHECK (kind IN ('DIGEST','VOID','DISCOUNT','REFUND','CASH','CAP','OWN_WAIT'));
