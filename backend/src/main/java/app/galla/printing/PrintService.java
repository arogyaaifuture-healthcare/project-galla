package app.galla.printing;
import app.galla.printing.PrintDtos.*;
import java.util.List;
import java.util.UUID;

public interface PrintService {
  List<PrinterView> printers(UUID tenant, UUID outlet);
  PrinterView createPrinter(UUID tenant, UUID user, PrinterIn in);
  PrinterView updatePrinter(UUID tenant, UUID user, UUID id, PrinterPatch patch);
  PrintResult test(UUID tenant, UUID user, UUID printerId);
  PrintResult printBill(UUID tenant, UUID user, UUID bill, PrintIn in);
  PrintResult printKot(UUID tenant, UUID user, UUID kot, PrintIn in);
}
