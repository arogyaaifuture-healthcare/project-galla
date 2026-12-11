package app.galla.shifts;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.common.Money;
import app.galla.policy.PolicyService;
import app.galla.reporting.DayCloseGuard;
import app.galla.shifts.ShiftDtos.*;
import app.galla.shifts.ShiftRepository.Row;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plan 25.10. One open shift per cashier and per counter; the cashier counts the drawer before seeing the expected figure. */
@Service
class DefaultShiftService implements ShiftService {
  private final ShiftRepository repo; private final PolicyService policy; private final DayCloseGuard dayClose; private final AuditLog audit; private final Clock clock;
  DefaultShiftService(ShiftRepository repo, PolicyService policy, DayCloseGuard dayClose, AuditLog audit, Clock clock) { this.repo = repo; this.policy = policy; this.dayClose = dayClose; this.audit = audit; this.clock = clock; }

  private static ApiException unprocessable(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private static boolean manager(String role) { return "OWNER".equals(role) || "MANAGER".equals(role); }
  private static BigDecimal money(String s) { return Money.round(new BigDecimal(s)); }
  private static String text(BigDecimal v) { return v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(); }
  private void log(UUID t, UUID u, String action, UUID id, Map<String, Object> data) { audit.record(AuditEvent.tenantUser(t, u, action, "cashier_shift", id, data)); }

  /** Expected cash in the drawer. Cash payments count the amount applied to bills (change already handed back). */
  static BigDecimal expected(Totals x) {
    return new BigDecimal(x.openingFloat()).add(new BigDecimal(x.cashPayments())).add(new BigDecimal(x.cashTips())).add(new BigDecimal(x.cashSettlements())).add(new BigDecimal(x.payIns()))
        .subtract(new BigDecimal(x.cashRefunds())).subtract(new BigDecimal(x.payOuts())).subtract(new BigDecimal(x.drops()));
  }

  private Row mine(UUID t, UUID user, String role, Row r) {
    if (!manager(role) && !r.cashierId().equals(user)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "This shift belongs to another cashier.");
    return r;
  }
  private ShiftView view(UUID t, String role, Row r) {
    var totals = repo.totals(t, r.id());
    boolean open = "OPEN".equals(r.status());
    boolean showExpected = !open || manager(role);
    String expected = !open ? text(r.expectedCash()) : manager(role) ? text(expected(totals)) : null;
    String variance = !open ? text(r.variance()) : null;
    return new ShiftView(r.id(), r.outletId(), r.cashierId(), r.cashierName(), r.deviceId(), r.businessDate(), r.status(), r.openedAt(), r.closedAt(), text(r.openingFloat()), r.countedCash() == null ? null : text(r.countedCash()),
        showExpected ? expected : null, variance, r.handoverTo(), r.closedBy(), r.note(), totals, repo.byMethod(t, r.id()), repo.movements(t, r.id()));
  }

  @Override @Transactional
  public ShiftView open(UUID t, UUID user, String role, OpenIn in) {
    var outlet = repo.outlet(t, in.outletId()).orElseThrow(() -> ApiException.notFound("Outlet"));
    var float_ = money(in.openingFloat());
    var now = clock.instant();
    var date = BusinessDate.of(now, outlet.timezone(), outlet.dayStartHour());
    dayClose.requireOpen(t, in.outletId(), date);
    if (repo.openShiftOfCashier(t, user).isPresent()) throw ApiException.conflict("SHIFT_ALREADY_OPEN", "You already have an open shift. Close it before opening another.");
    if (in.deviceId() != null) {
      if (!repo.deviceInOutlet(t, in.outletId(), in.deviceId())) throw ApiException.notFound("Counter");
      if (repo.openShiftOfDevice(t, in.deviceId()).isPresent()) throw ApiException.conflict("SHIFT_ALREADY_OPEN", "This counter already has an open shift. Close it first.");
    }
    UUID id;
    try { id = repo.insert(t, in.outletId(), in.deviceId(), user, date, float_, now); }
    catch (DuplicateKeyException e) { throw ApiException.conflict("SHIFT_ALREADY_OPEN", "A shift is already open for this cashier or counter."); }
    log(t, user, "SHIFT_OPENED", id, Map.of("openingFloat", text(float_), "outletId", in.outletId().toString()));
    return view(t, role, repo.find(t, id).orElseThrow());
  }

  @Override @Transactional(readOnly = true)
  public Optional<ShiftView> current(UUID t, UUID user, String role, UUID outlet) { return repo.openOf(t, outlet, user).map(r -> view(t, role, r)); }

  @Override @Transactional(readOnly = true)
  public List<ShiftSummary> list(UUID t, UUID user, String role, UUID outletId, LocalDate date) {
    var outlet = repo.outlet(t, outletId).orElseThrow(() -> ApiException.notFound("Outlet"));
    var d = date != null ? date : BusinessDate.of(clock.instant(), outlet.timezone(), outlet.dayStartHour());
    return repo.list(t, outletId, d, manager(role) ? null : user).stream().map(r -> {
      boolean closed = "CLOSED".equals(r.status());
      return new ShiftSummary(r.id(), r.cashierName(), r.status(), r.businessDate(), r.openedAt(), r.closedAt(), text(r.openingFloat()), closed ? text(r.countedCash()) : null, closed ? text(r.expectedCash()) : null, closed ? text(r.variance()) : null);
    }).toList();
  }

  @Override @Transactional(readOnly = true)
  public ShiftView get(UUID t, UUID user, String role, UUID id) { return view(t, role, mine(t, user, role, repo.find(t, id).orElseThrow(() -> ApiException.notFound("Shift")))); }

  @Override @Transactional
  public ShiftView addMovement(UUID t, UUID user, String role, UUID id, MovementIn in) {
    var s = mine(t, user, role, repo.lock(t, id).orElseThrow(() -> ApiException.notFound("Shift")));
    if (!"OPEN".equals(s.status())) throw ApiException.conflict("SHIFT_NOT_OPEN", "This shift is already closed.");
    var amount = money(in.amount());
    if (amount.signum() <= 0) throw unprocessable("AMOUNT_INVALID", "Amount must be greater than zero");
    if (!policy.isActiveReason(t, "CASH_MOVEMENT", in.reasonCode())) throw unprocessable("REASON_INVALID", "Pick a reason from the list.");
    var movement = repo.insertMovement(t, s.outletId(), id, in.kind(), amount, in.reasonCode(), blank(in.note()), user, clock.instant());
    var data = new HashMap<String, Object>(); data.put("kind", in.kind()); data.put("amount", text(amount)); data.put("reason", in.reasonCode()); data.put("movementId", movement.toString());
    log(t, user, "CASH_MOVEMENT", id, data);
    return view(t, role, repo.find(t, id).orElseThrow());
  }

  private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

  @Override @Transactional
  public ShiftView close(UUID t, UUID user, String role, UUID id, CloseIn in) {
    var s = mine(t, user, role, repo.lock(t, id).orElseThrow(() -> ApiException.notFound("Shift")));
    if (!"OPEN".equals(s.status())) throw ApiException.conflict("SHIFT_NOT_OPEN", "This shift is already closed.");
    var counted = money(in.countedCash());
    var expected = expected(repo.totals(t, id));
    var variance = counted.subtract(expected);
    var note = blank(in.note());
    if (variance.signum() != 0 && (note == null || note.length() < 3)) throw unprocessable("SHIFT_NOTE_REQUIRED", "The count is " + (variance.signum() < 0 ? "short" : "over") + " by " + text(variance.abs()) + ". Write a short note saying why.");
    if (in.handoverTo() != null) {
      if (in.handoverTo().equals(s.cashierId()) || !repo.userInTenant(t, in.handoverTo())) throw unprocessable("HANDOVER_INVALID", "Pick another active staff member to hand over to.");
    }
    repo.close(t, id, counted, expected, variance, user, in.handoverTo(), note, clock.instant());
    var data = new HashMap<String, Object>(); data.put("counted", text(counted)); data.put("expected", text(expected)); data.put("variance", text(variance)); data.put("closedForOther", !s.cashierId().equals(user));
    log(t, user, "SHIFT_CLOSED", id, data);
    if (variance.signum() != 0) log(t, user, "SHIFT_VARIANCE", id, data);
    return view(t, role, repo.find(t, id).orElseThrow());
  }
}
