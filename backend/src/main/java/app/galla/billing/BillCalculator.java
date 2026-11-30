package app.galla.billing;

import app.galla.common.ApiException;
import app.galla.common.Money;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * The bill arithmetic (plan section 5.3). A pure function: no database, no clock, no randomness, so the same input always gives the same bill.
 * Reproduces tools/reference/bill_calculator.py and billCalculator.mjs exactly (golden vectors in tools/reference/golden_bill_vectors.json).
 * Rounding is HALF_UP to two decimals, applied only where the plan says so; everything in between keeps full precision.
 */
public final class BillCalculator {
  private BillCalculator() {}

  public record TaxComponent(String name, BigDecimal rate) {}
  /** sortKey must be unique per line: it fixes the canonical order, so the result never depends on how the caller ordered the list. */
  public record Line(String sortKey, UUID orderItemId, String name, BigDecimal quantity, BigDecimal unitPrice, List<TaxComponent> taxComponents) {}
  public enum DiscountKind { PERCENT, AMOUNT }
  public record Discount(DiscountKind kind, BigDecimal value) {}
  public enum RoundOff { NONE, NEAREST_1 }
  /** A charge that is not discounted and not part of the service-charge base (delivery, packaging ...). */
  public record Charge(String type, String name, BigDecimal amount, List<TaxComponent> taxComponents) {}
  public record Options(boolean pricesIncludeTax, RoundOff roundOff, Discount discount, BigDecimal serviceChargePercent, List<TaxComponent> serviceChargeComponents,
                        BigDecimal deliveryCharge, List<TaxComponent> deliveryComponents, List<Charge> extraCharges) {
    public static Options simple(boolean inclusive, RoundOff roundOff) { return new Options(inclusive, roundOff, null, BigDecimal.ZERO, List.of(), BigDecimal.ZERO, List.of(), List.of()); }
    public Options withDiscount(Discount d) { return new Options(pricesIncludeTax, roundOff, d, serviceChargePercent, serviceChargeComponents, deliveryCharge, deliveryComponents, extraCharges); }
  }
  public record TaxPart(String name, BigDecimal rate, BigDecimal amount) {}
  /** type is ITEM, SERVICE_CHARGE, DELIVERY_CHARGE or the type of an extra charge. */
  public record BillLine(int lineNo, String type, UUID orderItemId, String name, BigDecimal quantity, BigDecimal unitPrice, BigDecimal gross, BigDecimal discount,
                         BigDecimal taxable, BigDecimal tax, BigDecimal total, List<TaxPart> taxParts) {}
  public record Result(BigDecimal subtotal, BigDecimal discountTotal, BigDecimal taxTotal, BigDecimal totalBeforeRoundOff, BigDecimal roundOff, BigDecimal grandTotal, List<BillLine> lines) {}

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
  private static final MathContext MC = new MathContext(28, RoundingMode.HALF_EVEN);   // same as the reference implementations

  public static Result calculate(List<Line> input, Options o) {
    var lines = new ArrayList<>(input);
    lines.sort(Comparator.comparing(Line::sortKey));                                   // step 0: canonical order
    int n = lines.size();
    var gross = new BigDecimal[n]; BigDecimal subtotal = Money.ZERO;
    for (int i = 0; i < n; i++) { var l = lines.get(i); gross[i] = Money.round(l.quantity().multiply(l.unitPrice())); subtotal = subtotal.add(gross[i]); }   // steps 1-2

    BigDecimal discountTotal = Money.ZERO;                                              // step 3
    if (o.discount() != null) {
      var v = o.discount().value();
      if (o.discount().kind() == DiscountKind.PERCENT) {
        if (v.signum() <= 0 || v.compareTo(HUNDRED) > 0) throw invalid();
        discountTotal = Money.round(subtotal.multiply(v).divide(HUNDRED, MC));
      } else {
        if (v.signum() <= 0) throw invalid();
        if (v.compareTo(subtotal) > 0) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "DISCOUNT_EXCEEDS_SUBTOTAL", "The discount is more than the bill amount");
        discountTotal = Money.round(v);
      }
    }
    long[] weights = new long[n]; for (int i = 0; i < n; i++) weights[i] = Money.toCents(gross[i]);
    long[] alloc = Money.allocate(Money.toCents(discountTotal), weights);               // step 4

    var out = new ArrayList<BillLine>();
    for (int i = 0; i < n; i++) {
      var l = lines.get(i); var disc = Money.fromCents(alloc[i]); var net = gross[i].subtract(disc);
      var t = tax(net, l.taxComponents(), o.pricesIncludeTax());
      out.add(new BillLine(0, "ITEM", l.orderItemId(), l.name(), l.quantity(), l.unitPrice(), gross[i], disc, t.taxable, t.tax, t.total, t.parts));
    }
    if (o.serviceChargePercent() != null && o.serviceChargePercent().signum() > 0) {      // step 5
      var sc = Money.round(subtotal.subtract(discountTotal).multiply(o.serviceChargePercent()).divide(HUNDRED, MC));
      if (sc.signum() > 0) out.add(charge("SERVICE_CHARGE", "Service charge", sc, o.serviceChargeComponents(), o.pricesIncludeTax()));
    }
    if (o.deliveryCharge() != null && o.deliveryCharge().signum() > 0) out.add(charge("DELIVERY_CHARGE", "Delivery charge", Money.round(o.deliveryCharge()), o.deliveryComponents(), o.pricesIncludeTax()));   // step 5b
    var extras = new ArrayList<>(o.extraCharges() == null ? List.<Charge>of() : o.extraCharges());
    extras.sort(Comparator.comparing(Charge::type).thenComparing(Charge::name));
    for (var e : extras) if (e.amount().signum() > 0) out.add(charge(e.type(), e.name(), Money.round(e.amount()), e.taxComponents(), o.pricesIncludeTax()));

    BigDecimal taxTotal = Money.ZERO, before = Money.ZERO;                              // step 7
    var numbered = new ArrayList<BillLine>();
    for (int i = 0; i < out.size(); i++) {
      var b = out.get(i); taxTotal = taxTotal.add(b.tax()); before = before.add(b.total());
      numbered.add(new BillLine(i + 1, b.type(), b.orderItemId(), b.name(), b.quantity(), b.unitPrice(), b.gross(), b.discount(), b.taxable(), b.tax(), b.total(), b.taxParts()));
    }
    var grand = o.roundOff() == RoundOff.NONE ? before : before.setScale(0, RoundingMode.HALF_UP).setScale(2, RoundingMode.HALF_UP);
    return new Result(subtotal, discountTotal, taxTotal, before, grand.subtract(before), grand, List.copyOf(numbered));
  }

  private static BillLine charge(String type, String name, BigDecimal amount, List<TaxComponent> comps, boolean inclusive) {
    var t = tax(amount, comps, inclusive);
    return new BillLine(0, type, null, name, BigDecimal.ONE, amount, amount, Money.ZERO, t.taxable, t.tax, t.total, t.parts);
  }

  private record Taxed(BigDecimal taxable, BigDecimal tax, BigDecimal total, List<TaxPart> parts) {}

  /** Step 6. Exclusive: tax is added per component. Inclusive: the price already holds the tax, which is split out and shared between components. */
  private static Taxed tax(BigDecimal net, List<TaxComponent> comps, boolean inclusive) {
    if (comps == null || comps.isEmpty()) return new Taxed(net, Money.ZERO, net, List.of());
    BigDecimal totalRate = BigDecimal.ZERO; for (var c : comps) totalRate = totalRate.add(c.rate());
    if (!inclusive) {
      var parts = new ArrayList<TaxPart>(); BigDecimal t = Money.ZERO;
      for (var c : comps) { var x = Money.round(net.multiply(c.rate()).divide(HUNDRED, MC)); parts.add(new TaxPart(c.name(), c.rate(), x)); t = t.add(x); }
      return new Taxed(net, t, net.add(t), parts);
    }
    if (totalRate.signum() == 0) { var parts = new ArrayList<TaxPart>(); for (var c : comps) parts.add(new TaxPart(c.name(), c.rate(), Money.ZERO)); return new Taxed(net, Money.ZERO, net, parts); }
    var taxable = Money.round(net.multiply(HUNDRED).divide(HUNDRED.add(totalRate), MC));
    var tax = net.subtract(taxable);
    long[] w = new long[comps.size()]; for (int i = 0; i < w.length; i++) w[i] = comps.get(i).rate().movePointRight(2).setScale(0, RoundingMode.HALF_EVEN).longValueExact();
    long[] shares = Money.allocate(Money.toCents(tax), w);
    var parts = new ArrayList<TaxPart>(); for (int i = 0; i < w.length; i++) parts.add(new TaxPart(comps.get(i).name(), comps.get(i).rate(), Money.fromCents(shares[i])));
    return new Taxed(taxable, tax, net, parts);
  }

  private static ApiException invalid() { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", "The discount value is not valid"); }
}
