-- V021 — the placeholder STANDARD plan switches every known feature on, so a new trial is not crippled before the super admin edits plans.
UPDATE plans SET features = '{"inventory":true,"delivery":true,"ai_summary":true,"whatsapp_bills":true,"exports":true,"online_orders":true,"gateway_payments":true,"data_requests":true}'::jsonb
WHERE code = 'STANDARD' AND features = '{}'::jsonb;
