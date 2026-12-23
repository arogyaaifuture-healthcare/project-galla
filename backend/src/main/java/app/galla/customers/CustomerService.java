package app.galla.customers;

import app.galla.customers.CustomerDtos.*;
import java.util.List;
import java.util.UUID;

public interface CustomerService {
  CustomerView create(UUID tenant, UUID user, CustomerIn in);
  CustomerView update(UUID tenant, UUID user, UUID id, CustomerIn in);
  CustomerDetail detail(UUID tenant, UUID id);
  List<CustomerRow> list(UUID tenant, String q, boolean owingOnly);
  List<LapsedRow> lapsed(UUID tenant, int days);
  CustomerView settle(UUID tenant, UUID user, UUID id, SettleIn in);
  CustomerView adjust(UUID tenant, UUID user, UUID id, LedgerAdjustIn in);
  CustomerView adjustPoints(UUID tenant, UUID user, UUID id, PointsAdjustIn in);
  LoyaltyView program(UUID tenant);
  LoyaltyView saveProgram(UUID tenant, UUID user, LoyaltyIn in);
  /** Puts a customer on an order that is not yet paid, or takes them off when customerId is null. */
  CustomerView attach(UUID tenant, UUID user, UUID order, UUID customerId);
  CustomerView orderCustomer(UUID tenant, UUID order);
  List<TokenRow> tokens(UUID tenant, UUID outlet);
}
