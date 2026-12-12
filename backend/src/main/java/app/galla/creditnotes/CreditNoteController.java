package app.galla.creditnotes;

import app.galla.creditnotes.CreditNoteDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')")
class CreditNoteController {
  private final CreditNoteService svc;
  CreditNoteController(CreditNoteService svc) { this.svc = svc; }

  @RequiresActiveSubscription @PostMapping("/bills/{id}/credit-notes") @ResponseStatus(HttpStatus.CREATED)
  CreditNoteView create(@PathVariable UUID id, @Valid @RequestBody CreditNoteIn in, @RequestHeader(value = "X-Override-Token", required = false) String token) {
    var u = CurrentUser.get(); return svc.create(u.tenantId(), u.userId(), u.role(), id, in, token);
  }
  @GetMapping("/bills/{id}/refundable") Refundable refundable(@PathVariable UUID id) { return svc.refundable(CurrentUser.get().tenantId(), id); }
  @GetMapping("/bills/{id}/credit-notes") List<CreditNoteView> forBill(@PathVariable UUID id) { return svc.forBill(CurrentUser.get().tenantId(), id); }
  @GetMapping("/credit-notes/{id}") CreditNoteView get(@PathVariable UUID id) { return svc.get(CurrentUser.get().tenantId(), id); }
}
