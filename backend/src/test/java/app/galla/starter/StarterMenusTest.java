package app.galla.starter;
import static org.junit.jupiter.api.Assertions.*;
import app.galla.starter.StarterDtos.TemplateItem;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.HashSet;
import org.junit.jupiter.api.Test;

class StarterMenusTest {
  private final StarterMenus menus = new StarterMenus(new ObjectMapper());

  @Test void bothMenusLoadWithTheExpectedShape() {
    assertEquals(2, menus.all().size());
    var dhaba = menus.byKey("dhaba").orElseThrow(); var pizza = menus.byKey("pizza").orElseThrow();
    assertEquals(10, dhaba.categories().size()); assertEquals(116, dhaba.categories().stream().mapToInt(c -> c.items().size()).sum());
    assertEquals(5, pizza.categories().size()); assertEquals(23, pizza.categories().stream().mapToInt(c -> c.items().size()).sum());
    assertTrue(menus.byKey("sushi").isEmpty());
  }

  @Test void everyItemHasAValidNameFoodTypePriceAndNoDuplicates() {
    for (var t : menus.all()) {
      var seen = new HashSet<String>();
      for (var c : t.categories()) {
        assertTrue(c.name().length() <= 80, c.name());
        for (var i : c.items()) {
          assertTrue(seen.add((c.name() + "|" + i.name()).toLowerCase()), "duplicate " + i.name());
          assertTrue(i.name().length() <= 120 && !i.name().isBlank(), i.name());
          assertTrue(java.util.List.of("VEG", "NON_VEG", "EGG", "NA").contains(i.foodType()), i.name());
          assertTrue(i.sizes().isEmpty() ^ i.price() == null, "either sizes or one price: " + i.name());
          for (var p : prices(i)) assertTrue(p.signum() > 0 && p.scale() == 2, i.name());
          assertTrue(i.sizes().size() != 1, "one size is just a price: " + i.name());
          var names = new HashSet<String>(); i.sizes().forEach(s -> assertTrue(names.add(s.name()), "size repeated in " + i.name()));
        }
      }
    }
  }

  @Test void sizesAreOrderedSmallToLargeSoTheFirstIsTheLowestPrice() {
    for (var t : menus.all()) for (var c : t.categories()) for (var i : c.items()) {
      var p = prices(i);
      for (int k = 1; k < p.size(); k++) assertTrue(p.get(k).compareTo(p.get(k - 1)) >= 0, i.name() + " sizes should rise");
    }
  }

  @Test void spotChecksAgainstThePrintedMenus() {
    var pizza = menus.byKey("pizza").orElseThrow();
    var margherita = pizza.categories().get(0).items().get(0);
    assertEquals("Margherita", margherita.name()); assertEquals("Regular", margherita.sizes().get(0).name()); assertEquals("89.00", margherita.sizes().get(0).price()); assertEquals("239.00", margherita.sizes().get(2).price());
    var dhaba = menus.byKey("dhaba").orElseThrow();
    var tikka = dhaba.categories().get(0).items().get(0);
    assertEquals("Paneer Tikka", tikka.name()); assertEquals("120.00", tikka.sizes().get(0).price()); assertEquals("220.00", tikka.sizes().get(1).price());
  }

  private static java.util.List<BigDecimal> prices(TemplateItem i) { return i.sizes().isEmpty() ? java.util.List.of(new BigDecimal(i.price())) : i.sizes().stream().map(s -> new BigDecimal(s.price())).toList(); }
}
