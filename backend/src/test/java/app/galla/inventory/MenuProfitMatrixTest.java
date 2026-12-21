package app.galla.inventory;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.inventory.StockOpsDtos.MenuProfitRow;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MenuProfitMatrixTest {
  private static MenuProfitMatrix.Dish dish(String name, String price, String cost, String qty) {
    var q = new BigDecimal(qty); var p = new BigDecimal(price);
    return new MenuProfitMatrix.Dish("MENU_ITEM", UUID.randomUUID(), name, p, cost == null ? null : new BigDecimal(cost), q, p.multiply(q));
  }
  private static String group(MenuProfitMatrix.Result r, String name) {
    return r.rows().stream().filter(x -> x.name().equals(name)).map(MenuProfitRow::group).findFirst().orElseThrow();
  }

  @Test void sortsDishesIntoFourGroups() {
    var r = MenuProfitMatrix.classify(List.of(
        dish("Star", "200", "60", "100"), dish("Workhorse", "100", "80", "100"),
        dish("Puzzle", "300", "90", "5"), dish("Dog", "80", "70", "5")));
    assertTrue(r.enoughData());
    assertEquals("STAR", group(r, "Star"));
    assertEquals("WORKHORSE", group(r, "Workhorse"));
    assertEquals("PUZZLE", group(r, "Puzzle"));
    assertEquals("DOG", group(r, "Dog"));
    var w = r.rows().stream().filter(x -> x.name().equals("Workhorse")).findFirst().orElseThrow();
    assertNotNull(w.suggestedPrice());
    assertEquals(0, new BigDecimal("110.00").compareTo(w.suggestedPrice()), "capped at 10% of the price");
  }

  @Test void neverGuessesAMissingCostAndNeedsEnoughDishes() {
    var r = MenuProfitMatrix.classify(List.of(dish("A", "100", "40", "10"), dish("B", "100", null, "10"), dish("C", "100", "40", "0")));
    assertFalse(r.enoughData());
    assertNull(r.averageMargin());
    assertEquals("TOO_FEW", group(r, "A"));
    assertEquals("COST_UNKNOWN", group(r, "B"));
    assertEquals("NO_SALES", group(r, "C"));
  }

  @Test void flagsDishesSoldBelowCost() {
    var r = MenuProfitMatrix.classify(List.of(dish("Loss", "50", "70", "10")));
    var row = r.rows().get(0);
    assertTrue(row.sellsBelowCost());
    assertTrue(row.advice().startsWith("This dish costs more than it sells for."));
  }

  @Test void priceRiseIsInFivesBetweenFiveAndAHundred() {
    assertEquals(0, new BigDecimal("5").compareTo(MenuProfitMatrix.rise(new BigDecimal("49"), new BigDecimal("50"), new BigDecimal("200"))));
    assertEquals(0, new BigDecimal("20").compareTo(MenuProfitMatrix.rise(new BigDecimal("10"), new BigDecimal("80"), new BigDecimal("200"))));
  }
}
