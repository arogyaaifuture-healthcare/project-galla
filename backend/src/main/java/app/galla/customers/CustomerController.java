package app.galla.customers;

import app.galla.customers.CustomerDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Customers, their account and points, loyalty settings, reservations and the takeaway token board. */
@RestController @RequestMapping("/api/v1")
class CustomerController {
  private static final String FRONT = "hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN')", BOSS = "hasAnyRole('OWNER','MANAGER')", ACCOUNTS = "hasAnyRole('OWNER','MANAGER','ACCOUNTANT')";
  private final CustomerService customers; private final ReservationService reservations;
  CustomerController(CustomerService customers, ReservationService reservations) { this.customers = customers; this.reservations = reservations; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @PreAuthorize(FRONT) @GetMapping("/customers") List<CustomerRow> list(@RequestParam(required = false) String q, @RequestParam(defaultValue = "false") boolean owing) { return customers.list(t(), q, owing); }
  @PreAuthorize(BOSS) @GetMapping("/customers/lapsed") List<LapsedRow> lapsed(@RequestParam(defaultValue = "30") int days) { return customers.lapsed(t(), days); }
  @PreAuthorize(FRONT) @GetMapping("/customers/{id}") CustomerDetail detail(@PathVariable UUID id) { return customers.detail(t(), id); }
  @RequiresActiveSubscription @PreAuthorize(FRONT) @PostMapping("/customers") CustomerView create(@Valid @RequestBody CustomerIn in) { return customers.create(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(BOSS) @PutMapping("/customers/{id}") CustomerView update(@PathVariable UUID id, @Valid @RequestBody CustomerIn in) { return customers.update(t(), u(), id, in); }
  @RequiresActiveSubscription @PreAuthorize(FRONT) @PostMapping("/customers/{id}/settle") CustomerView settle(@PathVariable UUID id, @Valid @RequestBody SettleIn in) { return customers.settle(t(), u(), id, in); }
  @RequiresActiveSubscription @PreAuthorize(BOSS) @PostMapping("/customers/{id}/adjust") CustomerView adjust(@PathVariable UUID id, @Valid @RequestBody LedgerAdjustIn in) { return customers.adjust(t(), u(), id, in); }
  @RequiresActiveSubscription @PreAuthorize(BOSS) @PostMapping("/customers/{id}/points") CustomerView points(@PathVariable UUID id, @Valid @RequestBody PointsAdjustIn in) { return customers.adjustPoints(t(), u(), id, in); }

  @PreAuthorize(FRONT) @GetMapping("/loyalty") LoyaltyView program() { return customers.program(t()); }
  @RequiresActiveSubscription @PreAuthorize(BOSS) @PutMapping("/loyalty") LoyaltyView saveProgram(@Valid @RequestBody LoyaltyIn in) { return customers.saveProgram(t(), u(), in); }

  @PreAuthorize(FRONT) @GetMapping("/orders/{id}/customer") CustomerView orderCustomer(@PathVariable UUID id) { return customers.orderCustomer(t(), id); }
  @RequiresActiveSubscription @PreAuthorize(FRONT) @PutMapping("/orders/{id}/customer") CustomerView attach(@PathVariable UUID id, @RequestBody OrderCustomerIn in) { return customers.attach(t(), u(), id, in.customerId()); }

  @PreAuthorize(FRONT) @GetMapping("/reservations") List<ReservationView> day(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) { return reservations.day(t(), outletId, date); }
  @RequiresActiveSubscription @PreAuthorize(FRONT) @PostMapping("/reservations") ReservationView book(@Valid @RequestBody ReservationIn in) { return reservations.create(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(FRONT) @PutMapping("/reservations/{id}") ReservationView change(@PathVariable UUID id, @Valid @RequestBody ReservationIn in) { return reservations.update(t(), u(), id, in); }
  @RequiresActiveSubscription @PreAuthorize(FRONT) @PostMapping("/reservations/{id}/{action}")
  ReservationView act(@PathVariable UUID id, @PathVariable String action, @RequestBody(required = false) @Valid CustomerReasonIn in) { return reservations.act(t(), u(), id, action, in == null ? null : in.reason()); }

  @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN','KITCHEN')") @GetMapping("/kitchen/tokens") List<TokenRow> tokens(@RequestParam UUID outletId) { return customers.tokens(t(), outletId); }
}
