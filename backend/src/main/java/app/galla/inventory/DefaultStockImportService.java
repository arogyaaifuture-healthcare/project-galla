package app.galla.inventory;

import app.galla.common.ApiException;
import app.galla.inventory.InventoryDtos.*;
import app.galla.inventory.RecipeDtos.*;
import app.galla.inventory.StockOpsDtos.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class DefaultStockImportService implements StockImportService {
  private static final Logger log = LoggerFactory.getLogger(DefaultStockImportService.class);
  private static final int MAX_ROWS = 1000;
  private final InventoryService inventory; private final InventoryRepository inv; private final RecipeService recipes; private final StockImportRepository repo; private final TransactionTemplate tx;
  DefaultStockImportService(InventoryService inventory, InventoryRepository inv, RecipeService recipes, StockImportRepository repo, PlatformTransactionManager tm) {
    this.inventory = inventory; this.inv = inv; this.recipes = recipes; this.repo = repo;
    this.tx = new TransactionTemplate(tm); this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /** One thing to do for the file: {@code line} is the spreadsheet row number shown in an error. */
  private record Step(int line, Runnable run) {}
  private record Table(List<String> header, List<List<String>> data) {
    String col(List<String> r, String name) { int i = header.indexOf(name); return i < 0 || i >= r.size() ? "" : r.get(i).trim(); }
  }

  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private static Table table(StockImportIn in, String... required) {
    List<List<String>> rows;
    try { rows = StockCsv.parse(in.csv()); } catch (IllegalArgumentException e) { throw bad("CSV_INVALID", e.getMessage()); }
    if (rows.isEmpty()) throw bad("CSV_EMPTY", "The file has no rows");
    var header = rows.get(0).stream().map(h -> h.trim().toLowerCase(Locale.ROOT).replace(' ', '_')).toList();
    for (var need : required) if (!header.contains(need)) throw bad("CSV_HEADER", "The first row must have the column " + need + " (found: " + String.join(", ", header) + ")");
    var data = rows.subList(1, rows.size());
    if (data.size() > MAX_ROWS) throw bad("CSV_TOO_LARGE", "At most " + MAX_ROWS + " rows can be imported at once");
    return new Table(header, data);
  }
  private static BigDecimal number(String s, String what, boolean required) {
    if (s.isEmpty()) { if (required) throw bad("CSV_ROW", what + " is required"); return null; }
    try { var v = new BigDecimal(s.replace(",", "")); if (v.signum() < 0) throw bad("CSV_ROW", what + " cannot be negative"); return v; }
    catch (NumberFormatException e) { throw bad("CSV_ROW", what + " must be a number (found \"" + s + "\")"); }
  }
  private static String message(RuntimeException e) {
    if (e instanceof ApiException a) return a.getMessage();
    log.warn("Stock import row failed", e);
    return "This row could not be saved.";
  }

  /** Check pass first (every row tried for real, then undone). Only a clean file is written, and only when it was not just a check. */
  private StockImportResult execute(boolean dryRun, int rows, List<Step> steps, List<StockImportError> early) {
    var errors = new ArrayList<>(early);
    if (errors.isEmpty()) for (var s : steps) errors.addAll(attempt(s, true));
    if (!errors.isEmpty()) return new StockImportResult(dryRun, rows, 0, errors);
    if (dryRun) return new StockImportResult(true, rows, steps.size(), List.of());
    int done = 0;
    for (var s : steps) { var e = attempt(s, false); if (e.isEmpty()) done++; else errors.addAll(e); }
    return new StockImportResult(false, rows, done, errors);
  }
  private List<StockImportError> attempt(Step s, boolean undo) {
    try { tx.executeWithoutResult(st -> { s.run().run(); if (undo) st.setRollbackOnly(); }); return List.of(); }
    catch (RuntimeException e) { return List.of(new StockImportError(s.line(), message(e))); }
  }

  @Override public StockImportResult items(UUID t, UUID user, StockImportIn in) {
    var tb = table(in, "name", "base_unit");
    var errors = new ArrayList<StockImportError>(); var steps = new ArrayList<Step>(); var seen = new HashSet<String>();
    int line = 1;
    for (var r : tb.data()) {
      line++; int n = line;
      try {
        var name = tb.col(r, "name"); if (name.isEmpty() || name.length() > 80) throw bad("CSV_ROW", "Name is required (up to 80 characters)");
        if (!seen.add(name.toLowerCase(Locale.ROOT))) throw bad("CSV_ROW", "\"" + name + "\" appears twice in the file");
        var base = tb.col(r, "base_unit").toLowerCase(Locale.ROOT); var purchase = tb.col(r, "purchase_unit").toLowerCase(Locale.ROOT); if (purchase.isEmpty()) purchase = base;
        var kind = tb.col(r, "kind").toUpperCase(Locale.ROOT); if (kind.isEmpty()) kind = "RAW";
        if (!List.of("RAW", "PREP", "RETAIL").contains(kind)) throw bad("CSV_ROW", "kind must be RAW, PREP or RETAIL");
        var toBase = number(tb.col(r, "purchase_to_base"), "purchase_to_base", false);
        var reorder = number(tb.col(r, "reorder_level"), "reorder_level", false); var par = number(tb.col(r, "par_level"), "par_level", false);
        var cat = tb.col(r, "category"); var sku = tb.col(r, "sku"); var barcode = tb.col(r, "barcode");
        var finalPurchase = purchase; var finalKind = kind;
        steps.add(new Step(n, () -> {
          UUID catId = null;
          if (!cat.isEmpty()) catId = inventory.categories(t).stream().filter(c -> c.name().equalsIgnoreCase(cat)).map(CategoryView::id).findFirst().orElseGet(() -> inventory.addCategory(t, user, new CategoryIn(cat, 0)).id());
          inventory.addItem(t, user, new ItemIn(name, sku.isEmpty() ? null : sku, barcode.isEmpty() ? null : barcode, catId, finalKind, base, finalPurchase, toBase, null, reorder, par, true, null));
        }));
      } catch (RuntimeException e) { errors.add(new StockImportError(n, message(e))); }
    }
    return execute(in.dryRun(), tb.data().size(), steps, errors);
  }

  @Override public StockImportResult opening(UUID t, UUID user, UUID outlet, StockImportIn in) {
    if (!inv.outletExists(t, outlet)) throw ApiException.notFound("Outlet");
    var tb = table(in, "item", "quantity", "unit", "unit_price");
    var byName = repo.stockItemsByName(t);
    var errors = new ArrayList<StockImportError>(); var steps = new ArrayList<Step>(); var seen = new HashSet<String>();
    int line = 1;
    for (var r : tb.data()) {
      line++; int n = line;
      try {
        var name = tb.col(r, "item").toLowerCase(Locale.ROOT); var id = byName.get(name);
        if (id == null) throw bad("CSV_ROW", "No stock item named \"" + tb.col(r, "item") + "\". Import or add the item first.");
        if (!seen.add(name)) throw bad("CSV_ROW", "\"" + tb.col(r, "item") + "\" appears twice in the file");
        var qty = number(tb.col(r, "quantity"), "quantity", true); if (qty.signum() == 0) throw bad("CSV_ROW", "quantity must be above zero");
        var unit = tb.col(r, "unit").toLowerCase(Locale.ROOT); if (unit.isEmpty()) throw bad("CSV_ROW", "unit is required (g, kg, ml, l, pcs ...)");
        var price = number(tb.col(r, "unit_price"), "unit_price", true);
        steps.add(new Step(n, () -> inventory.opening(t, user, new OpeningIn(outlet, id, qty, unit, price))));
      } catch (RuntimeException e) { errors.add(new StockImportError(n, message(e))); }
    }
    return execute(in.dryRun(), tb.data().size(), steps, errors);
  }

  @Override public StockImportResult recipes(UUID t, UUID user, UUID outlet, StockImportIn in) {
    if (!inv.outletExists(t, outlet)) throw ApiException.notFound("Outlet");
    var tb = table(in, "menu_item", "ingredient", "quantity", "unit");
    var items = repo.stockItemsByName(t); var menu = repo.menuItemsByName(t, outlet);
    var errors = new ArrayList<StockImportError>();
    var lines = new LinkedHashMap<UUID, List<RecipeLineIn>>(); var firstLine = new LinkedHashMap<UUID, Integer>();
    var seenPairs = new HashSet<String>();
    int line = 1;
    for (var r : tb.data()) {
      line++; int n = line;
      try {
        var mname = tb.col(r, "menu_item").toLowerCase(Locale.ROOT); var ids = menu.get(mname);
        if (ids == null) throw bad("CSV_ROW", "No menu item named \"" + tb.col(r, "menu_item") + "\" in this outlet");
        if (ids.size() > 1) throw bad("CSV_ROW", "\"" + tb.col(r, "menu_item") + "\" is the name of more than one menu item. Rename one of them first.");
        var ing = items.get(tb.col(r, "ingredient").toLowerCase(Locale.ROOT));
        if (ing == null) throw bad("CSV_ROW", "No stock item named \"" + tb.col(r, "ingredient") + "\"");
        if (!seenPairs.add(ids.get(0) + "|" + ing)) throw bad("CSV_ROW", "\"" + tb.col(r, "ingredient") + "\" appears twice for " + tb.col(r, "menu_item") + ". Add the quantities together.");
        var qty = number(tb.col(r, "quantity"), "quantity", true); if (qty.signum() == 0) throw bad("CSV_ROW", "quantity must be above zero");
        var unit = tb.col(r, "unit").toLowerCase(Locale.ROOT); if (unit.isEmpty()) throw bad("CSV_ROW", "unit is required");
        var waste = number(tb.col(r, "wastage_percent"), "wastage_percent", false);
        lines.computeIfAbsent(ids.get(0), k -> new ArrayList<>()).add(new RecipeLineIn(ing, qty, unit, waste));
        firstLine.putIfAbsent(ids.get(0), n);
      } catch (RuntimeException e) { errors.add(new StockImportError(n, message(e))); }
    }
    var steps = new ArrayList<Step>();
    for (var e : lines.entrySet()) {
      var id = e.getKey(); var ls = e.getValue();
      steps.add(new Step(firstLine.get(id), () -> recipes.save(t, user, outlet, "MENU_ITEM", id, new RecipeIn(ls, false, null, "Imported from a spreadsheet"))));
    }
    return execute(in.dryRun(), tb.data().size(), steps, errors);
  }
}
