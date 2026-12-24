-- V043: when less stock arrives than was sent, the receiving outlet says why.
ALTER TABLE stock_transfer_lines ADD COLUMN shortfall_reason text CHECK (shortfall_reason IN ('DAMAGED','MISSING','OTHER'));
