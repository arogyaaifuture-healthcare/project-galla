package app.galla.offline;
import app.galla.common.ApiException;
import app.galla.offline.BillingPackDtos.*;
import app.galla.offline.BillingPackRepository.SubscriptionTimes;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class DefaultBillingPackService implements BillingPackService {
  private final BillingPackRepository repo; private final Clock clock;
  DefaultBillingPackService(BillingPackRepository repo, Clock clock) { this.repo = repo; this.clock = clock; }
  @Override public BillingPack pack(UUID t, UUID outlet) {
    var s = repo.settings(t, outlet).orElseThrow(() -> ApiException.notFound("Outlet"));
    List<TaxPart> service = s.serviceTaxProfileId() == null ? List.of() : repo.profileParts(t, s.serviceTaxProfileId());
    var items = repo.itemParts(t, outlet).entrySet().stream().map(e -> new ItemTax(e.getKey(), e.getValue())).toList();
    return new BillingPack(outlet, s.timezone(), s.dayStartHour(), s.fiscalYearStartMonth(), s.pricesIncludeTax(), s.roundOffMode(), s.serviceChargePercent(), service, s.cashierDiscountLimitPercent(), s.shiftsRequired(), s.offlineMaxHours(), repo.subscription(t).map(x -> SubscriptionTimes.endsAccess(x, clock.instant())).orElse(null), items, repo.paymentAccounts(t, outlet), clock.instant());
  }
}
