package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.*;
import java.util.UUID;

/** Bulk entry of stock items, opening stock and recipes from a CSV. A check (dryRun) tries every row for real and undoes it; a real import writes nothing unless every row is good. */
public interface StockImportService {
  StockImportResult items(UUID tenant, UUID user, StockImportIn in);
  StockImportResult opening(UUID tenant, UUID user, UUID outlet, StockImportIn in);
  StockImportResult recipes(UUID tenant, UUID user, UUID outlet, StockImportIn in);
}
