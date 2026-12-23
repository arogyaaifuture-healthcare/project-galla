package app.galla.customers;

import app.galla.customers.CustomerDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for customers, their ledger and loyalty points. */
public interface CustomerRepository {
  record BillFacts(UUID id, UUID outletId, UUID customerId, String status, String billNumber, BigDecimal grandTotal, BigDecimal subtotal, BigDecimal discount, LocalDate businessDate, UUID actor) {}
  record Note(BigDecimal total, UUID by) {}

  UUID insert(UUID tenant, CustomerIn in, String phone);
  void update(UUID tenant, UUID id, CustomerIn in, String phone);
  boolean phoneTaken(UUID tenant, String phone, UUID except);
  Optional<CustomerView> get(UUID tenant, UUID id);
  List<LapsedRow> lapsed(UUID tenant, java.time.LocalDate before, int limit);
  List<CustomerRow> list(UUID tenant, String q, boolean owingOnly, int limit);
  List<LedgerEntry> ledger(UUID tenant, UUID customer, int limit);
  List<PointsEntry> points(UUID tenant, UUID customer, int limit);
  /** Locks the customer row and returns the credit limit, or empty when the customer is not in this tenant. */
  Optional<BigDecimal> lockForCredit(UUID tenant, UUID customer);
  BigDecimal balance(UUID customer);
  int pointsBalance(UUID customer);
  void ledgerEntry(UUID tenant, UUID customer, UUID outlet, String type, BigDecimal amount, UUID bill, UUID payment, UUID creditNote, String method, String reference, String reason, UUID shift, LocalDate date, UUID by);
  void pointsEntry(UUID tenant, UUID customer, UUID outlet, String type, int points, UUID bill, UUID creditNote, Instant expiresAt, String reason, UUID by);
  Optional<LoyaltyView> program(UUID tenant);
  void saveProgram(UUID tenant, LoyaltyIn in);
  /** Sets the customer on an open order. False when the order is not this tenant's or already has a paid bill. */
  boolean attach(UUID tenant, UUID order, UUID customer);
  Optional<UUID> orderCustomer(UUID tenant, UUID order);
  Optional<BillFacts> bill(UUID tenant, UUID bill);
  /** Sum of points for one kind of entry on a bill. */
  int billPoints(UUID bill, String... types);
  BigDecimal billLedger(UUID bill, String... types);
  BigDecimal billOnAccount(UUID bill);
  BigDecimal billLoyaltyAmount(UUID bill);
  Optional<Note> creditNote(UUID tenant, UUID creditNote);
  UUID tenantOf(UUID customer);
  java.time.ZoneId zone(UUID tenant, UUID outlet);
  Optional<LocalDate> businessDate(UUID tenant, UUID outlet, Instant now);
  List<UUID> customersWithExpiredPoints(Instant now);
  /** {earned points already past expiry, points already expired, points consumed (redeemed or reversed), balance}. */
  int[] expiryFigures(UUID customer, Instant now);
  List<TokenRow> tokens(UUID tenant, UUID outlet);
}
