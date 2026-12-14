package app.galla.inventory;

import app.galla.inventory.CountDtos.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface CountService {
  CountView start(UUID tenant, UUID user, CountIn in);
  List<CountRow> list(UUID tenant, UUID outlet);
  CountView get(UUID tenant, UUID id);
  CountView saveLines(UUID tenant, UUID user, UUID id, CountLinesIn in);
  CountView submit(UUID tenant, UUID user, UUID id);
  /** A different person from the one who submitted. Posts one stock correction per item with a difference. */
  CountView approve(UUID tenant, UUID user, UUID id);
  CountView cancel(UUID tenant, UUID user, UUID id);

  List<WastageRow> wastage(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<PurchaseRow> purchases(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<ConsumptionRow> consumption(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<DeadStockRow> deadStock(UUID tenant, UUID outlet, int days);
}
