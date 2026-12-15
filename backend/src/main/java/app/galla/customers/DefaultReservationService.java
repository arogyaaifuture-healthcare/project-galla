package app.galla.customers;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.customers.CustomerDtos.*;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultReservationService implements ReservationService {
  private static final String[] OPEN = {"BOOKED", "CONFIRMED"};
  private final ReservationRepository repo; private final CustomerRepository customers; private final AuditLog audit; private final Clock clock;
  DefaultReservationService(ReservationRepository repo, CustomerRepository customers, AuditLog audit, Clock clock) { this.repo = repo; this.customers = customers; this.audit = audit; this.clock = clock; }
  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  private String check(UUID t, ReservationIn in) {
    if (customers.businessDate(t, in.outletId(), clock.instant()).isEmpty()) throw ApiException.notFound("Outlet");
    if (in.tableId() != null && !repo.tableInOutlet(t, in.outletId(), in.tableId())) throw bad("BAD_TABLE", "Pick a table of this outlet");
    if (in.customerId() != null && !repo.customerExists(t, in.customerId())) throw ApiException.notFound("Customer");
    if (in.reservedFor().isBefore(clock.instant().minus(1, ChronoUnit.DAYS))) throw bad("IN_THE_PAST", "That time has already passed");
    return in.guestPhone() == null || in.guestPhone().isBlank() ? null : DefaultCustomerService.phone(in.guestPhone());
  }
  /** Only the table-and-time overlap rule means "already booked"; any other database complaint is a real error. */
  private static RuntimeException clash(DataIntegrityViolationException e) {
    if (e.getMessage() == null || !e.getMessage().contains("exclusion constraint")) return e;
    return ApiException.conflict("TABLE_BOOKED", "That table is already booked for part of this time");
  }
  private static int minutes(ReservationIn in) { return in.durationMinutes() == null ? 90 : in.durationMinutes(); }

  @Override @Transactional public ReservationView create(UUID t, UUID u, ReservationIn in) {
    var phone = check(t, in);
    try {
      var id = repo.insert(t, u, in, phone, minutes(in), in.source() == null ? "STAFF" : in.source());
      audit.record(AuditEvent.tenantUser(t, u, "RESERVATION_CREATED", "reservation", id, Map.of("guest", in.guestName(), "partySize", in.partySize(), "for", in.reservedFor().toString())));
      return repo.get(t, id).orElseThrow();
    } catch (DataIntegrityViolationException e) { throw clash(e); }
  }
  @Override @Transactional public ReservationView update(UUID t, UUID u, UUID id, ReservationIn in) {
    var cur = repo.get(t, id).orElseThrow(() -> ApiException.notFound("Reservation"));
    if (!in.outletId().equals(cur.outletId())) throw bad("OUTLET_FIXED", "A reservation cannot move to another outlet");
    if (!"BOOKED".equals(cur.status()) && !"CONFIRMED".equals(cur.status())) throw ApiException.conflict("NOT_EDITABLE", "Only a booked or confirmed reservation can be changed");
    var phone = check(t, in);
    try { repo.update(t, id, in, phone, minutes(in)); }
    catch (DataIntegrityViolationException e) { throw clash(e); }
    audit.record(AuditEvent.tenantUser(t, u, "RESERVATION_UPDATED", "reservation", id, Map.of("guest", in.guestName(), "for", in.reservedFor().toString())));
    return repo.get(t, id).orElseThrow();
  }
  @Override @Transactional(readOnly = true) public List<ReservationView> day(UUID t, UUID outlet, LocalDate date) {
    customers.businessDate(t, outlet, clock.instant()).orElseThrow(() -> ApiException.notFound("Outlet"));
    var zone = customers.zone(t, outlet);
    var from = date.atStartOfDay(zone).toInstant(); var to = date.plusDays(1).atStartOfDay(zone).toInstant();
    return repo.between(t, outlet, from, to);
  }
  @Override @Transactional public ReservationView act(UUID t, UUID u, UUID id, String action, String reason) {
    repo.get(t, id).orElseThrow(() -> ApiException.notFound("Reservation"));
    boolean ok = switch (action) {
      case "confirm" -> repo.move(t, id, "CONFIRMED", new String[] {"BOOKED"}, null, null);
      case "seat" -> repo.move(t, id, "SEATED", OPEN, clock.instant(), null);
      case "complete" -> repo.move(t, id, "COMPLETED", new String[] {"SEATED"}, null, null);
      case "no-show" -> repo.move(t, id, "NO_SHOW", OPEN, null, null);
      case "cancel" -> {
        if (reason == null || reason.isBlank()) throw bad("REASON_REQUIRED", "Say why it is cancelled");
        yield repo.move(t, id, "CANCELLED", OPEN, null, reason.trim());
      }
      default -> throw bad("BAD_ACTION", "Unknown action");
    };
    if (!ok) throw ApiException.conflict("BAD_STATE", "This reservation cannot be moved that way from its current status");
    audit.record(AuditEvent.tenantUser(t, u, "RESERVATION_" + action.toUpperCase().replace('-', '_'), "reservation", id, Map.of("reason", reason == null ? "" : reason)));
    return repo.get(t, id).orElseThrow();
  }
}
