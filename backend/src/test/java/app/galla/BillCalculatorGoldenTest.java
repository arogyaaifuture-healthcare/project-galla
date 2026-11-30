package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import app.galla.billing.BillCalculator;
import app.galla.billing.BillCalculator.*;
import app.galla.common.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** Every golden vector (tools/reference/golden_bill_vectors.json, V1-V11 and more) must come out exactly, plus the 7 invariants on 10 000 random bills each. */
class BillCalculatorGoldenTest {
  static final JsonNode GOLDEN;
  static { try { GOLDEN = new ObjectMapper().readTree(Files.readString(Path.of("../tools/reference/golden_bill_vectors.json"))); } catch (Exception e) { throw new ExceptionInInitializerError(e); } }

  static List<TaxComponent> comps(JsonNode n) { var l = new ArrayList<TaxComponent>(); if (n != null) n.forEach(c -> l.add(new TaxComponent(c.get(0).asText(), new BigDecimal(c.get(1).asText())))); return l; }
  static Options options(JsonNode in) {
    Discount d = null; var dn = in.get("discount");
    if (dn != null && !dn.isNull()) d = new Discount(DiscountKind.valueOf(dn.get(0).asText()), new BigDecimal(dn.get(1).asText()));
    var extras = new ArrayList<Charge>(); in.path("extraCharges").forEach(e -> extras.add(new Charge(e.get("type").asText(), e.get("name").asText(), new BigDecimal(e.get("amount").asText()), comps(e.get("comps")))));
    return new Options(in.get("pricesIncludeTax").asBoolean(), RoundOff.valueOf(in.path("roundOffMode").asText("NEAREST_1")), d, new BigDecimal(in.path("serviceChargePercent").asText("0")), comps(in.get("serviceChargeComps")),
        new BigDecimal(in.path("deliveryCharge").asText("0")), comps(in.get("deliveryComps")), extras);
  }
  static List<Line> lines(JsonNode in) {
    var l = new ArrayList<Line>();
    in.get("lines").forEach(x -> l.add(new Line(x.get("id").asText(), null, x.get("name").asText(), new BigDecimal(x.get("qty").asText()), new BigDecimal(x.get("unitPrice").asText()), comps(x.get("comps")))));
    return l;
  }
  static String m(BigDecimal x) { return x.setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString(); }

  @TestFactory Stream<DynamicTest> everyGoldenBillCase() {
    var cases = new ArrayList<JsonNode>(); GOLDEN.get("billCases").forEach(cases::add);
    assertTrue(cases.size() >= 11, "the golden file holds at least V1-V11");
    return cases.stream().map(c -> DynamicTest.dynamicTest(c.get("name").asText(), () -> {
      var in = c.get("input"); var exp = c.get("expected");
      if (exp.has("error")) { var ex = assertThrows(ApiException.class, () -> BillCalculator.calculate(lines(in), options(in))); assertEquals(exp.get("error").asText(), ex.code()); return; }
      var r = BillCalculator.calculate(lines(in), options(in));
      assertEquals(exp.get("subtotal").asText(), m(r.subtotal())); assertEquals(exp.get("discountTotal").asText(), m(r.discountTotal())); assertEquals(exp.get("taxTotal").asText(), m(r.taxTotal()));
      assertEquals(exp.get("totalBeforeRoundOff").asText(), m(r.totalBeforeRoundOff())); assertEquals(exp.get("roundOff").asText(), m(r.roundOff())); assertEquals(exp.get("grandTotal").asText(), m(r.grandTotal()));
      assertEquals(exp.get("lines").size(), r.lines().size());
      for (int i = 0; i < r.lines().size(); i++) {
        var got = r.lines().get(i); var want = exp.get("lines").get(i);
        assertEquals(i + 1, got.lineNo());
        assertEquals(want.get("type").asText(), got.type()); assertEquals(want.get("name").asText(), got.name());
        assertEquals(want.get("gross").asText(), m(got.gross())); assertEquals(want.get("discount").asText(), m(got.discount())); assertEquals(want.get("taxable").asText(), m(got.taxable()));
        assertEquals(want.get("tax").asText(), m(got.tax())); assertEquals(want.get("total").asText(), m(got.total()));
        assertEquals(want.get("comps").size(), got.taxParts().size());
        for (int j = 0; j < got.taxParts().size(); j++) {
          var wc = want.get("comps").get(j); var gp = got.taxParts().get(j);
          assertEquals(wc.get(0).asText(), gp.name()); assertEquals(0, new BigDecimal(wc.get(1).asText()).compareTo(gp.rate())); assertEquals(wc.get(2).asText(), m(gp.amount()));
        }
      }
    }));
  }
  @Test void inputOrderNeverMattersForAnyGoldenCase() {
    int n = 0;
    for (var c : GOLDEN.get("billCases")) {
      if (c.get("expected").has("error")) continue;
      var in = c.get("input"); var a = BillCalculator.calculate(lines(in), options(in)); var rev = lines(in); Collections.reverse(rev); var b = BillCalculator.calculate(rev, options(in));
      assertEquals(a, b, c.get("name").asText()); n++;
    }
    assertTrue(n >= 10);
  }

  // ---- invariants on random bills (plan 5.3: the same seven that the Python reference passes) ----
  static final List<List<TaxComponent>> PROFILES = List.of(List.of(), List.of(new TaxComponent("CGST", new BigDecimal("2.5")), new TaxComponent("SGST", new BigDecimal("2.5"))),
      List.of(new TaxComponent("CGST", new BigDecimal("9")), new TaxComponent("SGST", new BigDecimal("9"))), List.of(new TaxComponent("IGST", new BigDecimal("12"))), List.of(new TaxComponent("X", new BigDecimal("0")), new TaxComponent("Y", new BigDecimal("0"))),
      List.of(new TaxComponent("GST", new BigDecimal("5")), new TaxComponent("CESS", new BigDecimal("1.5")), new TaxComponent("LOCAL", new BigDecimal("0.33"))));
  record Case(List<Line> lines, Options options) {}
  static Case randomCase(Random r) {
    int n = 1 + r.nextInt(8); var l = new ArrayList<Line>();
    for (int i = 0; i < n; i++) l.add(new Line(String.format("%04d", i), UUID.randomUUID(), "I" + i, BigDecimal.valueOf(1 + r.nextInt(5000), 3), BigDecimal.valueOf(r.nextInt(100000), 2), PROFILES.get(r.nextInt(PROFILES.size()))));
    boolean inclusive = r.nextBoolean(); Discount d = null;
    var subtotal = BillCalculator.calculate(l, Options.simple(false, RoundOff.NONE)).subtotal();
    int k = r.nextInt(3);
    if (k == 1) d = new Discount(DiscountKind.PERCENT, BigDecimal.valueOf(1 + r.nextInt(10000), 2));
    else if (k == 2 && subtotal.signum() > 0) d = new Discount(DiscountKind.AMOUNT, BigDecimal.valueOf(1 + r.nextInt(Math.max(1, subtotal.movePointRight(2).intValue())), 2).min(subtotal));
    if (d != null && d.kind() == DiscountKind.PERCENT && d.value().compareTo(BigDecimal.valueOf(100)) > 0) d = new Discount(DiscountKind.PERCENT, BigDecimal.valueOf(100));
    if (d != null && d.kind() == DiscountKind.AMOUNT && subtotal.signum() == 0) d = null;
    var sc = r.nextBoolean() ? BigDecimal.valueOf(r.nextInt(2000), 2) : BigDecimal.ZERO;
    var dc = r.nextBoolean() ? BigDecimal.valueOf(r.nextInt(20000), 2) : BigDecimal.ZERO;
    var extras = r.nextBoolean() ? List.of(new Charge("PACKAGING_CHARGE", "Packaging", BigDecimal.valueOf(r.nextInt(5000), 2), PROFILES.get(r.nextInt(PROFILES.size())))) : List.<Charge>of();
    return new Case(l, new Options(inclusive, r.nextBoolean() ? RoundOff.NEAREST_1 : RoundOff.NONE, d, sc, PROFILES.get(r.nextInt(PROFILES.size())), dc, PROFILES.get(r.nextInt(PROFILES.size())), extras));
  }
  @Test void sevenInvariantsHoldOnTenThousandRandomBills() {
    var rnd = new Random(20261130);
    for (int it = 0; it < 10_000; it++) {
      var c = randomCase(rnd); Result res = BillCalculator.calculate(c.lines(), c.options());
      var discSum = BigDecimal.ZERO; var totSum = BigDecimal.ZERO; var taxSum = BigDecimal.ZERO; var partSum = BigDecimal.ZERO;
      for (var b : res.lines()) {
        if (b.type().equals("ITEM")) discSum = discSum.add(b.discount());
        totSum = totSum.add(b.total()); taxSum = taxSum.add(b.tax());
        for (var p : b.taxParts()) partSum = partSum.add(p.amount());
        assertTrue(b.gross().signum() >= 0 && b.discount().signum() >= 0 && b.taxable().signum() >= 0 && b.tax().signum() >= 0 && b.total().signum() >= 0, "amounts are never negative (case " + it + ")");   // 4
        var expected = c.options().pricesIncludeTax() ? b.gross().subtract(b.discount()) : b.taxable().add(b.tax());
        assertEquals(0, expected.compareTo(b.total()), "line total (case " + it + ")");
        if (!b.taxParts().isEmpty()) { var s = BigDecimal.ZERO; for (var p : b.taxParts()) s = s.add(p.amount()); assertEquals(0, s.compareTo(b.tax()), "components add up to the line tax (case " + it + ")"); }
      }
      assertEquals(0, discSum.compareTo(res.discountTotal()), "1: discount allocation (case " + it + ")");
      assertEquals(0, totSum.compareTo(res.totalBeforeRoundOff()), "2: line totals (case " + it + ")");
      assertEquals(0, res.totalBeforeRoundOff().add(res.roundOff()).compareTo(res.grandTotal()), "3: grand total (case " + it + ")");
      assertEquals(0, partSum.compareTo(res.taxTotal()), "5: components add up to the tax total (case " + it + ")");
      assertEquals(0, taxSum.compareTo(res.taxTotal()));
      assertTrue(res.grandTotal().signum() >= 0);
      assertEquals(res, BillCalculator.calculate(c.lines(), c.options()), "6: deterministic (case " + it + ")");
      var shuffled = new ArrayList<>(c.lines()); Collections.shuffle(shuffled, new Random(it));
      assertEquals(res, BillCalculator.calculate(shuffled, c.options()), "7: input order does not matter (case " + it + ")");
      if (c.options().roundOff() == RoundOff.NEAREST_1) assertEquals(0, res.grandTotal().remainder(BigDecimal.ONE).signum(), "whole rupees");
    }
  }
}
