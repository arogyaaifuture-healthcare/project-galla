package app.galla.shifts;

import app.galla.common.ApiException;
import app.galla.security.CurrentUser;
import app.galla.shifts.ShiftDtos.*;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Cashier shifts and the cash drawer. A cashier works with their own shift; owner and manager see all and may close one for someone else. */
@RestController @RequestMapping("/api/v1/shifts") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')")
public class ShiftController {
  private final ShiftService shifts;
  ShiftController(ShiftService shifts) { this.shifts = shifts; }

  @RequiresActiveSubscription @PostMapping @ResponseStatus(HttpStatus.CREATED)
  ShiftView open(@Valid @RequestBody OpenIn in) { var c = CurrentUser.get(); return shifts.open(c.tenantId(), c.userId(), c.role(), in); }
  @GetMapping("/current")
  ResponseEntity<ShiftView> current(@RequestParam UUID outletId) { var c = CurrentUser.get(); return shifts.current(c.tenantId(), c.userId(), c.role(), outletId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build()); }
  @GetMapping
  List<ShiftSummary> list(@RequestParam UUID outletId, @RequestParam(required = false) String date) {
    LocalDate d = null;
    if (date != null && !date.isBlank()) { try { d = LocalDate.parse(date.trim()); } catch (DateTimeParseException e) { throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "BAD_DATE", "Date must look like 2026-12-31"); } }
    var c = CurrentUser.get(); return shifts.list(c.tenantId(), c.userId(), c.role(), outletId, d);
  }
  @GetMapping("/{id}") ShiftView get(@PathVariable UUID id) { var c = CurrentUser.get(); return shifts.get(c.tenantId(), c.userId(), c.role(), id); }
  @RequiresActiveSubscription @PostMapping("/{id}/movements") @ResponseStatus(HttpStatus.CREATED)
  ShiftView movement(@PathVariable UUID id, @Valid @RequestBody MovementIn in) { var c = CurrentUser.get(); return shifts.addMovement(c.tenantId(), c.userId(), c.role(), id, in); }
  @RequiresActiveSubscription @PostMapping("/{id}/close")
  ShiftView close(@PathVariable UUID id, @Valid @RequestBody CloseIn in) { var c = CurrentUser.get(); return shifts.close(c.tenantId(), c.userId(), c.role(), id, in); }
}
