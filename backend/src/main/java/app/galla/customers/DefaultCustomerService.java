package app.galla.customers;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.customers.CustomerDtos.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultCustomerService implements CustomerService {
  private static final BigDecimal DEFAULT_SPEND = BigDecimal.valueOf(100);
  private final CustomerRepository repo; private final AuditLog audit; private final Clock clock; private final DefaultCustomerAccounts accounts; private final app.galla.shifts.ShiftGate shifts;
  DefaultCustomerService(CustomerRepository repo, AuditLog audit, Clock clock, DefaultCustomerAccounts accounts, app.galla.shifts.ShiftGate shifts) { this.repo = repo; this.audit = audit; this.clock = clock; this.accounts = accounts; this.shifts = shifts; }
  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  @Override @Transactional(readOnly = true) public List<LapsedRow> lapsed(UUID t, int days) {
    int d = Math.max(7, Math.min(365, days));
    return repo.lapsed(t, java.time.LocalDate.now(clock).minusDays(d), 200);
  }

  static String phone(String raw) {
    var p = raw == null ? "" : raw.replaceAll("[\\s\\-()]", "");
    if (!p.matches("^\\+?[0-9]{7,15}$")) throw bad("BAD_PHONE", "Phone number looks wrong");
    return p;
  }
  private CustomerView view(UUID t, UUID id) {
    var v = repo.get(t, id).orElseThrow(() -> ApiException.notFound("Customer"));
    return new CustomerView(v.id(), v.name(), v.phone(), v.email(), v.notes(), v.legalName(), v.gstin(), v.creditLimit(), v.balance(), v.creditAvailable(), accounts.available(id), v.visits(), v.spend(), v.lastVisit());
  }

  @Override @Transactional public CustomerView create(UUID t, UUID u, CustomerIn in) {
    var p = phone(in.phone());
    if (repo.phoneTaken(t, p, null)) throw ApiException.conflict("PHONE_EXISTS", "A customer with this phone number already exists");
    var id = repo.insert(t, in, p);
    audit.record(AuditEvent.tenantUser(t, u, "CUSTOMER_CREATED", "customer", id, Map.of("name", in.name())));
    return view(t, id);
  }
  @Override @Transactional public CustomerView update(UUID t, UUID u, UUID id, CustomerIn in) {
    var cur = repo.get(t, id).orElseThrow(() -> ApiException.notFound("Customer"));
    var p = phone(in.phone());
    if (repo.phoneTaken(t, p, id)) throw ApiException.conflict("PHONE_EXISTS", "A customer with this phone number already exists");
    var limit = in.creditLimit() == null ? BigDecimal.ZERO : in.creditLimit();
    repo.update(t, id, in, p);
    audit.record(AuditEvent.tenantUser(t, u, "CUSTOMER_UPDATED", "customer", id, Map.of("name", in.name(), "creditLimitBefore", cur.creditLimit().toPlainString(), "creditLimitAfter", limit.toPlainString())));
    return view(t, id);
  }
  @Override @Transactional(readOnly = true) public CustomerDetail detail(UUID t, UUID id) { return new CustomerDetail(view(t, id), repo.ledger(t, id, 100), repo.points(t, id, 100)); }
  @Override @Transactional(readOnly = true) public List<CustomerRow> list(UUID t, String q, boolean owing) { return repo.list(t, q == null || q.isBlank() ? null : q.trim(), owing, 200); }

  private java.time.LocalDate today(UUID t, UUID outlet) { return repo.businessDate(t, outlet, clock.instant()).orElseThrow(() -> ApiException.notFound("Outlet")); }

  @Override @Transactional public CustomerView settle(UUID t, UUID u, UUID id, SettleIn in) {
    var v = repo.get(t, id).orElseThrow(() -> ApiException.notFound("Customer"));
    repo.lockForCredit(t, id);
    var bal = repo.balance(id);
    if (bal.signum() <= 0) throw bad("NOTHING_DUE", "This customer owes nothing");
    if (in.amount().compareTo(bal) > 0) throw bad("MORE_THAN_DUE", "The customer owes " + bal.toPlainString() + ", which is less than this payment");
    repo.ledgerEntry(t, id, in.outletId(), "PAYMENT", in.amount().negate(), null, null, null, in.method(), in.reference() == null || in.reference().isBlank() ? null : in.reference().trim(), null, "CASH".equals(in.method()) ? shifts.forPayment(t, in.outletId(), u).orElse(null) : null, today(t, in.outletId()), u);
    audit.record(AuditEvent.tenantUser(t, u, "CUSTOMER_DUES_PAID", "customer", id, Map.of("amount", in.amount().toPlainString(), "method", in.method(), "name", v.name())));
    return view(t, id);
  }
  @Override @Transactional public CustomerView adjust(UUID t, UUID u, UUID id, LedgerAdjustIn in) {
    repo.get(t, id).orElseThrow(() -> ApiException.notFound("Customer"));
    if (in.amount().signum() == 0) throw bad("ZERO_ADJUSTMENT", "Enter an amount other than zero");
    repo.lockForCredit(t, id);
    repo.ledgerEntry(t, id, in.outletId(), "ADJUSTMENT", in.amount(), null, null, null, null, null, in.reason().trim(), null, today(t, in.outletId()), u);
    audit.record(AuditEvent.tenantUser(t, u, "CUSTOMER_BALANCE_ADJUSTED", "customer", id, Map.of("amount", in.amount().toPlainString(), "reason", in.reason().trim())));
    return view(t, id);
  }
  @Override @Transactional public CustomerView adjustPoints(UUID t, UUID u, UUID id, PointsAdjustIn in) {
    repo.get(t, id).orElseThrow(() -> ApiException.notFound("Customer"));
    if (in.points() == 0) throw bad("ZERO_ADJUSTMENT", "Enter a number of points other than zero");
    if (in.reason().trim().length() < 5) throw bad("REASON_TOO_SHORT", "Give a reason of at least 5 characters");
    repo.lockForCredit(t, id);
    if (in.points() < 0 && -in.points() > repo.pointsBalance(id)) throw bad("NOT_ENOUGH_POINTS", "The customer only has " + repo.pointsBalance(id) + " points");
    repo.pointsEntry(t, id, null, "ADJUST", in.points(), null, null, null, in.reason().trim(), u);
    audit.record(AuditEvent.tenantUser(t, u, "CUSTOMER_POINTS_ADJUSTED", "customer", id, Map.of("points", in.points(), "reason", in.reason().trim())));
    return view(t, id);
  }

  @Override @Transactional(readOnly = true) public LoyaltyView program(UUID t) {
    return repo.program(t).orElse(new LoyaltyView(false, DEFAULT_SPEND, "GRAND_TOTAL", BigDecimal.ONE, 100, BigDecimal.valueOf(50), null));
  }
  @Override @Transactional public LoyaltyView saveProgram(UUID t, UUID u, LoyaltyIn in) {
    repo.saveProgram(t, in);
    audit.record(AuditEvent.tenantUser(t, u, "LOYALTY_PROGRAM_SAVED", "loyalty_program", t, Map.of("enabled", in.enabled(), "spendPerPoint", in.spendPerPoint().toPlainString(), "rupeesPerPoint", in.rupeesPerPoint().toPlainString())));
    return program(t);
  }

  @Override @Transactional public CustomerView attach(UUID t, UUID u, UUID order, UUID customerId) {
    if (customerId != null) repo.get(t, customerId).orElseThrow(() -> ApiException.notFound("Customer"));
    if (!repo.attach(t, order, customerId)) throw ApiException.conflict("ORDER_NOT_EDITABLE", "The customer can only be changed on an order that is not paid or cancelled");
    audit.record(AuditEvent.tenantUser(t, u, "ORDER_CUSTOMER_SET", "order", order, Map.of("customerId", String.valueOf(customerId))));
    return customerId == null ? null : view(t, customerId);
  }
  @Override @Transactional(readOnly = true) public CustomerView orderCustomer(UUID t, UUID order) { return repo.orderCustomer(t, order).map(c -> view(t, c)).orElse(null); }
  @Override @Transactional(readOnly = true) public List<TokenRow> tokens(UUID t, UUID outlet) { return repo.tokens(t, outlet); }
}
