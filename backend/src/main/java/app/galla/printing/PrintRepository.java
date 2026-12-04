package app.galla.printing;
import app.galla.printing.PrintDtos.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port for printers, jobs and the few facts a print needs that the bill itself does not carry. */
public interface PrintRepository {
  record OutletInfo(UUID id, String name, List<String> address, String phone, String currency, String footer, String timezone) {}
  record BillMeta(OutletInfo outlet, String table, String orderType, String guests, String cashier) {}
  record KotLine(String qty, String name, List<String> extras, String note) {}
  record KotMeta(UUID outletId, UUID stationId, int kotNo, String station, int orderNo, String table, Instant createdAt, String captain, String timezone, List<KotLine> lines) {}

  boolean outletInTenant(UUID tenant, UUID outlet);
  boolean stationInOutlet(UUID tenant, UUID outlet, UUID station);
  boolean agentInOutlet(UUID tenant, UUID outlet, UUID agent);
  List<PrinterView> printers(UUID tenant, UUID outlet);
  Optional<PrinterView> printer(UUID tenant, UUID id);
  PrinterView insertPrinter(UUID tenant, PrinterIn in, String codePage);
  Optional<PrinterView> updatePrinter(UUID tenant, UUID id, PrinterPatch p);
  /** The active printer for a purpose; a KOT prefers the one assigned to its station, then one with no station. */
  Optional<PrinterView> defaultPrinter(UUID tenant, UUID outlet, String purpose, UUID stationOrNull);
  UUID insertJob(UUID tenant, UUID outlet, UUID printer, String docType, UUID refId, byte[] payload);
  Optional<UUID> billOutlet(UUID tenant, UUID bill);
  Optional<BillMeta> billMeta(UUID tenant, UUID bill);
  Optional<KotMeta> kotMeta(UUID tenant, UUID kot);
}
