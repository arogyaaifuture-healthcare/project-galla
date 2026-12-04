package app.galla.printing;
import app.galla.printing.PrintDtos.*;
import app.galla.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1")
public class PrintController {
  private final PrintService print;
  public PrintController(PrintService print) { this.print = print; }

  @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @GetMapping("/printers")
  List<PrinterView> printers(@RequestParam UUID outletId) { return print.printers(CurrentUser.get().tenantId(), outletId); }
  @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @PostMapping("/printers") @ResponseStatus(HttpStatus.CREATED)
  PrinterView create(@Valid @RequestBody PrinterIn in) { var c = CurrentUser.get(); return print.createPrinter(c.tenantId(), c.userId(), in); }
  @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @PatchMapping("/printers/{id}")
  PrinterView patch(@PathVariable UUID id, @Valid @RequestBody PrinterPatch p) { var c = CurrentUser.get(); return print.updatePrinter(c.tenantId(), c.userId(), id, p); }
  @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @PostMapping("/printers/{id}/test")
  PrintResult test(@PathVariable UUID id) { var c = CurrentUser.get(); return print.test(c.tenantId(), c.userId(), id); }

  @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')") @PostMapping("/bills/{id}/print")
  PrintResult bill(@PathVariable UUID id, @Valid @RequestBody(required = false) PrintIn in) { var c = CurrentUser.get(); return print.printBill(c.tenantId(), c.userId(), id, in == null ? new PrintIn(null, null) : in); }
  @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN','KITCHEN')") @PostMapping("/kots/{id}/print")
  PrintResult kot(@PathVariable UUID id, @Valid @RequestBody(required = false) PrintIn in) { var c = CurrentUser.get(); return print.printKot(c.tenantId(), c.userId(), id, in == null ? new PrintIn(null, null) : in); }
}
