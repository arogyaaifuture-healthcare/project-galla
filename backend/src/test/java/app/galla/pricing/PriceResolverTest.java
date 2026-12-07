package app.galla.pricing;
import static org.junit.jupiter.api.Assertions.*;
import app.galla.pricing.PriceResolver.Rule;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class PriceResolverTest {
  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  private static final UUID ITEM = UUID.fromString("00000000-0000-0000-0000-0000000000a1"), VAR = UUID.fromString("00000000-0000-0000-0000-0000000000b1"), CAT = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
  private static final Set<Integer> ALL = Set.of(1, 2, 3, 4, 5, 6, 7); private static final Set<String> ANY = Set.of("DINE_IN", "TAKEAWAY", "DELIVERY");
  private static int n = 0;

  private static Rule rule(String scope, String action, String value, int priority, String start, String end, Set<Integer> days) {
    var id = UUID.fromString(String.format("00000000-0000-0000-0000-%012d", ++n));
    return new Rule(id, "r" + n, scope, "ITEM".equals(scope) ? ITEM : null, "VARIANT".equals(scope) ? VAR : null, "CATEGORY".equals(scope) ? CAT : null, days,
        LocalTime.parse(start), LocalTime.parse(end), null, null, ANY, action, "PRICE_OVERRIDE".equals(action) ? new BigDecimal(value) : null, "PERCENT_OFF".equals(action) ? new BigDecimal(value) : null, priority);
  }
  private static Instant at(String local) { return LocalDateTime.parse(local).atZone(IST).toInstant(); }   // 2026-12-07 is a Monday
  private static Optional<PriceResolver.Resolved> go(List<Rule> rules, String local, UUID variant) { return PriceResolver.resolve(rules, IST, at(local), "DINE_IN", ITEM, variant, CAT, new BigDecimal("100.00")); }

  @Test void windowIsStartInclusiveEndExclusive() {
    var r = rule("ITEM", "PERCENT_OFF", "20", 0, "17:00", "19:00", ALL);
    assertTrue(go(List.of(r), "2026-12-07T16:59", null).isEmpty());
    assertEquals(new BigDecimal("80.00"), go(List.of(r), "2026-12-07T17:00", null).orElseThrow().price());
    assertEquals(new BigDecimal("80.00"), go(List.of(r), "2026-12-07T18:59", null).orElseThrow().price());
    assertTrue(go(List.of(r), "2026-12-07T19:00", null).isEmpty());
  }

  @Test void aWindowAcrossMidnightBelongsToTheDayItStarted() {
    var mon = rule("ITEM", "PERCENT_OFF", "50", 0, "22:00", "02:00", Set.of(1));
    assertTrue(go(List.of(mon), "2026-12-07T23:00", null).isPresent(), "Monday night");
    assertTrue(go(List.of(mon), "2026-12-08T01:00", null).isPresent(), "Tuesday 01:00 is still Monday's window");
    assertTrue(go(List.of(mon), "2026-12-08T02:00", null).isEmpty(), "end is exclusive");
    assertTrue(go(List.of(mon), "2026-12-07T01:00", null).isEmpty(), "Monday 01:00 belongs to Sunday's window");
    assertTrue(go(List.of(mon), "2026-12-08T23:00", null).isEmpty(), "Tuesday night is not a Monday window");
  }

  @Test void validDatesBelongToTheDayTheWindowStarts() {
    var base = rule("ITEM", "PERCENT_OFF", "50", 0, "22:00", "02:00", ALL);
    var r = new Rule(base.id(), base.name(), base.scope(), base.itemId(), null, null, ALL, base.start(), base.end(), LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 7), ANY, "PERCENT_OFF", null, new BigDecimal("50"), 0);
    assertTrue(go(List.of(r), "2026-12-08T01:00", null).isPresent(), "the next morning is still the 7th's window");
    assertTrue(go(List.of(r), "2026-12-08T23:00", null).isEmpty());
    assertTrue(go(List.of(r), "2026-12-06T23:00", null).isEmpty());
  }

  @Test void equalStartAndEndNeverMatches() { assertTrue(go(List.of(rule("ITEM", "PERCENT_OFF", "10", 0, "10:00", "10:00", ALL)), "2026-12-07T10:00", null).isEmpty()); }

  @Test void onlyTheOrderTypesOfTheRuleGetThePrice() {
    var r = rule("ITEM", "PERCENT_OFF", "10", 0, "00:00", "23:59", ALL);
    var delivery = new Rule(r.id(), r.name(), r.scope(), r.itemId(), null, null, ALL, r.start(), r.end(), null, null, Set.of("DELIVERY"), "PERCENT_OFF", null, new BigDecimal("10"), 0);
    assertTrue(PriceResolver.resolve(List.of(delivery), IST, at("2026-12-07T12:00"), "DINE_IN", ITEM, null, CAT, BigDecimal.TEN).isEmpty());
    assertTrue(PriceResolver.resolve(List.of(delivery), IST, at("2026-12-07T12:00"), "DELIVERY", ITEM, null, CAT, BigDecimal.TEN).isPresent());
  }

  @Test void highestPriorityWinsThenMoreSpecificScopeThenLowerPriceThenLowerId() {
    var cheapLowPriority = rule("ITEM", "PRICE_OVERRIDE", "10", 1, "00:00", "23:59", ALL);
    var dearHighPriority = rule("ITEM", "PRICE_OVERRIDE", "90", 5, "00:00", "23:59", ALL);
    assertEquals(dearHighPriority.id(), go(List.of(cheapLowPriority, dearHighPriority), "2026-12-07T12:00", null).orElseThrow().rule().id(), "priority beats price");
    var cat = rule("CATEGORY", "PERCENT_OFF", "50", 3, "00:00", "23:59", ALL);
    var item = rule("ITEM", "PERCENT_OFF", "5", 3, "00:00", "23:59", ALL);
    var variant = rule("VARIANT", "PERCENT_OFF", "1", 3, "00:00", "23:59", ALL);
    assertEquals(variant.id(), go(List.of(cat, item, variant), "2026-12-07T12:00", VAR).orElseThrow().rule().id(), "size beats item beats category");
    assertEquals(item.id(), go(List.of(cat, item), "2026-12-07T12:00", null).orElseThrow().rule().id());
    var a = rule("ITEM", "PERCENT_OFF", "30", 2, "00:00", "23:59", ALL); var b = rule("ITEM", "PERCENT_OFF", "40", 2, "00:00", "23:59", ALL);
    assertEquals(b.id(), go(List.of(a, b), "2026-12-07T12:00", null).orElseThrow().rule().id(), "lower resulting price");
    var c = rule("ITEM", "PERCENT_OFF", "30", 2, "00:00", "23:59", ALL); var d = rule("ITEM", "PERCENT_OFF", "30", 2, "00:00", "23:59", ALL);
    assertEquals(c.id(), go(List.of(d, c), "2026-12-07T12:00", null).orElseThrow().rule().id(), "lower id");
    assertEquals(c.id(), go(List.of(c, d), "2026-12-07T12:00", null).orElseThrow().rule().id(), "the same answer in any order");
  }

  @Test void noRuleNoPriceChangeAndRulesDoNotStack() {
    assertTrue(go(List.of(), "2026-12-07T12:00", null).isEmpty());
    var a = rule("ITEM", "PERCENT_OFF", "10", 0, "00:00", "23:59", ALL);
    var b = rule("CATEGORY", "PERCENT_OFF", "10", 0, "00:00", "23:59", ALL);
    assertEquals(new BigDecimal("90.00"), go(List.of(a, b), "2026-12-07T12:00", null).orElseThrow().price(), "one rule, not 81");
  }

  @Test void aFixedPriceOnAWholeItemSkipsLinesThatHaveASize() {
    var fixed = rule("ITEM", "PRICE_OVERRIDE", "50", 0, "00:00", "23:59", ALL);
    var pct = rule("ITEM", "PERCENT_OFF", "10", 0, "00:00", "23:59", ALL);
    assertTrue(go(List.of(fixed), "2026-12-07T12:00", VAR).isEmpty());
    assertEquals(new BigDecimal("50.00"), go(List.of(fixed), "2026-12-07T12:00", null).orElseThrow().price());
    assertEquals(new BigDecimal("90.00"), go(List.of(fixed, pct), "2026-12-07T12:00", VAR).orElseThrow().price());
  }

  @Test void percentOffRoundsHalfUpToPaise() {
    var r = rule("ITEM", "PERCENT_OFF", "12.5", 0, "00:00", "23:59", ALL);
    assertEquals(new BigDecimal("39.38"), PriceResolver.priceFor(r, new BigDecimal("45.00")), "39.375 rounds up");
    assertEquals(new BigDecimal("0.00"), PriceResolver.priceFor(rule("ITEM", "PERCENT_OFF", "100", 0, "00:00", "23:59", ALL), new BigDecimal("45.00")));
  }

  @Test void theClockOfTheOutletDecidesNotTheServers() {
    var r = rule("ITEM", "PERCENT_OFF", "20", 0, "17:00", "19:00", ALL);
    var utc = Instant.parse("2026-12-07T12:00:00Z");   // 17:30 in Kolkata
    assertTrue(PriceResolver.resolve(List.of(r), IST, utc, "DINE_IN", ITEM, null, CAT, BigDecimal.TEN).isPresent());
    assertTrue(PriceResolver.resolve(List.of(r), ZoneId.of("UTC"), utc, "DINE_IN", ITEM, null, CAT, BigDecimal.TEN).isEmpty());
  }

  private static final UUID T1 = UUID.fromString("00000000-0000-0000-0000-0000000000d1"), T2 = UUID.fromString("00000000-0000-0000-0000-0000000000d2"), AREA = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
  private static Rule withTables(String action, String value, int priority, Set<UUID> tables, Set<UUID> areas) {
    var b = rule("ITEM", action, value, priority, "00:00", "23:59", ALL);
    return new Rule(b.id(), b.name(), b.scope(), b.itemId(), null, null, ALL, b.start(), b.end(), null, null, Set.of("DINE_IN"), action, b.price(), b.percentOff(), priority,
        "PERCENT_MORE".equals(action) ? new BigDecimal(value) : null, tables, areas);
  }
  private static Optional<PriceResolver.Resolved> at(List<Rule> rules, UUID table, UUID area) { return PriceResolver.resolve(rules, IST, at("2026-12-07T12:00"), "DINE_IN", table, area, ITEM, null, CAT, new BigDecimal("100.00")); }

  @Test void aPercentExtraRaisesTheListPrice() {
    var r = withTables("PERCENT_MORE", "10", 0, Set.of(), Set.of());
    assertEquals(new BigDecimal("110.00"), at(List.of(r), null, null).orElseThrow().price());
    assertEquals(new BigDecimal("115.00"), PriceResolver.priceFor(withTables("PERCENT_MORE", "15", 0, Set.of(), Set.of()), new BigDecimal("100.00")));
  }
  @Test void aRuleForSomeTablesOnlyAppliesThere() {
    var r = withTables("PERCENT_MORE", "10", 0, Set.of(T1), Set.of());
    assertTrue(at(List.of(r), T1, AREA).isPresent()); assertTrue(at(List.of(r), T2, AREA).isEmpty(), "another table");
    assertTrue(at(List.of(r), null, null).isEmpty(), "an order without a table");
  }
  @Test void aRuleForAnAreaAppliesToEveryTableInIt() {
    var r = withTables("PERCENT_MORE", "10", 0, Set.of(), Set.of(AREA));
    assertTrue(at(List.of(r), T1, AREA).isPresent()); assertTrue(at(List.of(r), T2, AREA).isPresent());
    assertTrue(at(List.of(r), T2, UUID.randomUUID()).isEmpty(), "a table in another area");
  }
  @Test void namedTablesBeatAnAreaWhichBeatsEveryTableOnEqualPriority() {
    var all = withTables("PERCENT_MORE", "1", 0, Set.of(), Set.of()); var area = withTables("PERCENT_MORE", "2", 0, Set.of(), Set.of(AREA)); var table = withTables("PERCENT_MORE", "30", 0, Set.of(T1), Set.of());
    assertEquals(table.id(), at(List.of(all, area, table), T1, AREA).orElseThrow().rule().id(), "the dearest wins here only because it is the narrowest");
    assertEquals(area.id(), at(List.of(all, area, table), T2, AREA).orElseThrow().rule().id());
    assertEquals(all.id(), at(List.of(all, area, table), T2, UUID.randomUUID()).orElseThrow().rule().id());
    var strongAll = withTables("PERCENT_MORE", "5", 9, Set.of(), Set.of());
    assertEquals(strongAll.id(), at(List.of(strongAll, table), T1, AREA).orElseThrow().rule().id(), "priority still comes first");
  }
}
