package app.galla.billing;
import app.galla.billing.BillingDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Thin adapter for bills and payments. Cashiers, managers and owners bill and take payments; voiding is checked in the service by role. */
@RestController @RequestMapping("/api/v1") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')")
public class BillingController {
  private final BillingService bills; private final PaymentService payments; private final UpiPaymentService upi;
  public BillingController(BillingService bills, PaymentService payments, UpiPaymentService upi) { this.bills = bills; this.payments = payments; this.upi = upi; }

  @RequiresActiveSubscription @PostMapping("/orders/{orderId}/bills/preview")
  BillPreview preview(@PathVariable UUID orderId, @Valid @RequestBody BillIn in) { var c = CurrentUser.get(); return bills.preview(c.tenantId(), c.userId(), orderId, in); }
  @RequiresActiveSubscription @PostMapping("/orders/{orderId}/bills") @ResponseStatus(HttpStatus.CREATED)
  BillView generate(@PathVariable UUID orderId, @Valid @RequestBody BillIn in, @RequestHeader(value = "X-Override-Token", required = false) String token) {
    var c = CurrentUser.get(); return bills.generate(c.tenantId(), c.userId(), c.role(), orderId, in, token);
  }
  @GetMapping("/orders/{orderId}/bills") List<BillView> forOrder(@PathVariable UUID orderId) { return bills.forOrder(CurrentUser.get().tenantId(), orderId); }
  @GetMapping("/tip-staff") List<TipStaffView> tipStaff() { return bills.tipStaff(CurrentUser.get().tenantId()); }
  @GetMapping("/bills/{id}") BillView get(@PathVariable UUID id) { return bills.get(CurrentUser.get().tenantId(), id); }
  @RequiresActiveSubscription @PostMapping("/bills/{id}/void")
  BillView voidBill(@PathVariable UUID id, @Valid @RequestBody VoidIn in) { var c = CurrentUser.get(); return bills.voidBill(c.tenantId(), c.userId(), c.role(), id, in.reason()); }
  @RequiresActiveSubscription @PostMapping("/bills/{id}/payments") @ResponseStatus(HttpStatus.CREATED)
  BillView pay(@PathVariable UUID id, @Valid @RequestBody PaymentIn in) { var c = CurrentUser.get(); return payments.pay(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @PostMapping("/bills/{id}/upi-qr") @ResponseStatus(HttpStatus.CREATED)
  UpiQr upiQr(@PathVariable UUID id, @Valid @RequestBody(required = false) UpiQrIn in) { var c = CurrentUser.get(); return upi.createQr(c.tenantId(), c.userId(), id, in == null ? null : in.paymentAccountId(), in == null ? null : in.tipAmount(), in == null ? null : in.tipStaffId()); }
  @RequiresActiveSubscription @PostMapping("/payments/{id}/confirm")
  BillView confirm(@PathVariable UUID id, @Valid @RequestBody(required = false) ConfirmIn in) { var c = CurrentUser.get(); return upi.confirm(c.tenantId(), c.userId(), id, in == null ? null : in.reference()); }
  @RequiresActiveSubscription @PostMapping("/payments/{id}/cancel")
  BillView cancelPayment(@PathVariable UUID id) { var c = CurrentUser.get(); return upi.cancel(c.tenantId(), c.userId(), id); }
}
