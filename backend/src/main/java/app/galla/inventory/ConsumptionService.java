package app.galla.inventory;

import app.galla.inventory.RecipeDtos.NoRecipeReport;
import java.time.LocalDate;
import java.util.UUID;

/** Takes stock off when a bill is paid and puts it back on a void or restocked refund. None of these ever throw into billing. */
public interface ConsumptionService {
  void onPaid(UUID tenant, UUID bill, String source);
  void onVoid(UUID tenant, UUID bill);
  void onCreditNote(UUID tenant, UUID bill, UUID creditNote);
  /** Deducts stock for recently paid bills that have no deduction yet. Returns how many were done. */
  int retryMissing(UUID tenant, UUID outlet);
  NoRecipeReport noRecipe(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
}
