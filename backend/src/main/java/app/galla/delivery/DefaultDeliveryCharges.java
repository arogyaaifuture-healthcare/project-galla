package app.galla.delivery;

import app.galla.common.DeliveryCharges;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultDeliveryCharges implements DeliveryCharges {
  private final DeliveryRepository repo;
  DefaultDeliveryCharges(DeliveryRepository repo) { this.repo = repo; }

  static DeliveryCharge.Rules rules(DeliveryDtos.DeliverySettingsView s) {
    return new DeliveryCharge.Rules(s.mode(), s.flatCharge() == null ? BigDecimal.ZERO : new BigDecimal(s.flatCharge()), s.freeAbove() == null ? null : new BigDecimal(s.freeAbove()), s.maxRadiusKm() == null ? null : new BigDecimal(s.maxRadiusKm()), new BigDecimal(s.distanceFactor()));
  }

  @Override @Transactional(readOnly = true) public Optional<Applied> forOrder(UUID t, UUID orderId, BigDecimal subtotal) {
    var order = repo.order(t, orderId).filter(o -> "DELIVERY".equals(o.type()) && !"PARTNER".equals(o.source())).orElse(null);
    if (order == null) return Optional.empty();
    var d = repo.forOrder(t, orderId).orElse(null);
    if (d == null || repo.chargeBilled(orderId)) return Optional.empty();
    var s = repo.settings(t, order.outletId()).orElseThrow();
    var slabs = repo.slabs(order.outletId()).stream().map(x -> new DeliveryCharge.Slab(new BigDecimal(x.fromKm()), new BigDecimal(x.toKm()), new BigDecimal(x.charge()))).toList();
    var q = DeliveryCharge.quote(rules(s), slabs, d.distanceKm(), subtotal, d.chargeOverride());
    return q.charge().signum() <= 0 ? Optional.empty() : Optional.of(new Applied(q.charge(), s.taxProfileId(), q.reason()));
  }
}
