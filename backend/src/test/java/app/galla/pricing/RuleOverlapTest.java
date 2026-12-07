package app.galla.pricing;
import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Which rules clash: same target, a shared kind of order, a shared minute of the week and meeting date ranges. */
class RuleOverlapTest {
  private static final UUID ITEM = UUID.randomUUID();
  private static PriceResolver.Rule rule(UUID item, Set<Integer> days, String from, String to, Set<String> types, LocalDate validFrom, LocalDate validTo) {
    return new PriceResolver.Rule(UUID.randomUUID(), "r", "ITEM", item, null, null, days, LocalTime.parse(from), LocalTime.parse(to), validFrom, validTo, types, "PRICE_OVERRIDE", java.math.BigDecimal.TEN, null, 0);
  }
  private static final Set<String> ALL = Set.of("DINE_IN", "TAKEAWAY", "DELIVERY");
  private static final Set<Integer> WEEK = Set.of(1, 2, 3, 4, 5, 6, 7);
  private static boolean clash(PriceResolver.Rule a, PriceResolver.Rule b) { return RuleOverlap.clash(a, b); }

  @Test void sameItemSameTimeClashesButTouchingWindowsDoNot() {
    assertTrue(clash(rule(ITEM, WEEK, "17:00", "19:00", ALL, null, null), rule(ITEM, WEEK, "18:00", "20:00", ALL, null, null)));
    assertFalse(clash(rule(ITEM, WEEK, "17:00", "19:00", ALL, null, null), rule(ITEM, WEEK, "19:00", "21:00", ALL, null, null)), "one ends exactly when the other starts");
  }
  @Test void differentItemDaysOrderTypesOrDatesDoNotClash() {
    var base = rule(ITEM, Set.of(1, 2), "17:00", "19:00", Set.of("DINE_IN"), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
    assertFalse(clash(base, rule(UUID.randomUUID(), Set.of(1, 2), "17:00", "19:00", Set.of("DINE_IN"), null, null)));
    assertFalse(clash(base, rule(ITEM, Set.of(3, 4), "17:00", "19:00", Set.of("DINE_IN"), null, null)));
    assertFalse(clash(base, rule(ITEM, Set.of(1, 2), "17:00", "19:00", Set.of("DELIVERY"), null, null)));
    assertFalse(clash(base, rule(ITEM, Set.of(1, 2), "17:00", "19:00", Set.of("DINE_IN"), LocalDate.of(2026, 2, 1), null)));
    assertTrue(clash(base, rule(ITEM, Set.of(1, 2), "17:00", "19:00", Set.of("DINE_IN"), LocalDate.of(2026, 1, 31), null)), "they share 31 January");
  }
  @Test void overnightWindowsRunIntoTheNextDayIncludingSundayIntoMonday() {
    var sundayNight = rule(ITEM, Set.of(7), "22:00", "02:00", ALL, null, null);
    assertTrue(clash(sundayNight, rule(ITEM, Set.of(1), "01:00", "03:00", ALL, null, null)), "Sunday 22:00-02:00 reaches Monday 01:00");
    assertFalse(clash(sundayNight, rule(ITEM, Set.of(1), "02:00", "03:00", ALL, null, null)));
    assertFalse(clash(sundayNight, rule(ITEM, Set.of(7), "03:00", "05:00", ALL, null, null)));
  }
  @Test void aRuleDoesNotClashWithItself() {
    var r = rule(ITEM, WEEK, "17:00", "19:00", ALL, null, null);
    assertFalse(clash(r, r));
  }

  private static final UUID CAT = UUID.randomUUID();
  private static PriceResolver.Rule scoped(String scope, UUID item, UUID variant, UUID category, String action, int priority) {
    return new PriceResolver.Rule(UUID.randomUUID(), "r", scope, item, variant, category, WEEK, LocalTime.parse("17:00"), LocalTime.parse("19:00"), null, null, ALL, action, "PRICE_OVERRIDE".equals(action) ? java.math.BigDecimal.TEN : null,
        "PERCENT_OFF".equals(action) ? java.math.BigDecimal.TEN : null, priority);
  }

  @Test void categoryRulesClashWithItemAndSizeRulesInsideThatCategoryOnly() {
    var cat = scoped("CATEGORY", null, null, CAT, "PERCENT_OFF", 0);
    assertTrue(RuleOverlap.clash(new RuleOverlap.Located(cat, null, CAT), new RuleOverlap.Located(scoped("ITEM", ITEM, null, null, "PRICE_OVERRIDE", 0), ITEM, CAT)));
    assertTrue(RuleOverlap.clash(new RuleOverlap.Located(scoped("VARIANT", null, UUID.randomUUID(), null, "PRICE_OVERRIDE", 0), ITEM, CAT), new RuleOverlap.Located(cat, null, CAT)), "either way round");
    assertFalse(RuleOverlap.clash(new RuleOverlap.Located(cat, null, CAT), new RuleOverlap.Located(scoped("ITEM", ITEM, null, null, "PRICE_OVERRIDE", 0), ITEM, UUID.randomUUID())), "item in another category");
  }
  @Test void anItemRuleClashesWithItsSizeRulesOnlyWhenItIsAPercentOff() {
    var size = new RuleOverlap.Located(scoped("VARIANT", null, UUID.randomUUID(), null, "PRICE_OVERRIDE", 0), ITEM, CAT);
    assertTrue(RuleOverlap.clash(new RuleOverlap.Located(scoped("ITEM", ITEM, null, null, "PERCENT_OFF", 0), ITEM, CAT), size));
    assertFalse(RuleOverlap.clash(new RuleOverlap.Located(scoped("ITEM", ITEM, null, null, "PRICE_OVERRIDE", 0), ITEM, CAT), size), "a fixed item price never touches sized lines");
    assertFalse(RuleOverlap.clash(new RuleOverlap.Located(scoped("ITEM", UUID.randomUUID(), null, null, "PERCENT_OFF", 0), UUID.randomUUID(), CAT), size), "another item");
  }
  @Test void winnerIsPriorityThenSpecificityThenLowerPrice() {
    var item = scoped("ITEM", ITEM, null, null, "PRICE_OVERRIDE", 0); var cat = scoped("CATEGORY", null, null, CAT, "PERCENT_OFF", 0);
    assertEquals("THIS", RuleOverlap.winner(item, cat)); assertEquals("OTHER", RuleOverlap.winner(cat, item));
    assertEquals("OTHER", RuleOverlap.winner(item, scoped("CATEGORY", null, null, CAT, "PERCENT_OFF", 3)), "priority beats specificity");
    assertEquals("LOWER_PRICE", RuleOverlap.winner(item, scoped("ITEM", ITEM, null, null, "PRICE_OVERRIDE", 0)));
  }

  @Test void rulesForDifferentTablesDoNotClashButAnUnlimitedRuleClashesWithAnyTable() {
    var a = scoped("ITEM", ITEM, null, null, "PRICE_OVERRIDE", 0); var b = scoped("ITEM", ITEM, null, null, "PRICE_OVERRIDE", 0);
    var t1 = UUID.randomUUID(); var t2 = UUID.randomUUID();
    assertFalse(RuleOverlap.clash(new RuleOverlap.Located(a, ITEM, CAT, java.util.Set.of(t1)), new RuleOverlap.Located(b, ITEM, CAT, java.util.Set.of(t2))));
    assertTrue(RuleOverlap.clash(new RuleOverlap.Located(a, ITEM, CAT, java.util.Set.of(t1, t2)), new RuleOverlap.Located(b, ITEM, CAT, java.util.Set.of(t2))));
    assertTrue(RuleOverlap.clash(new RuleOverlap.Located(a, ITEM, CAT, java.util.Set.of(t1)), new RuleOverlap.Located(b, ITEM, CAT, null)));
  }
}
