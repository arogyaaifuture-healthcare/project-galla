package app.galla.guestorder;

import app.galla.catalog.CatalogService;
import app.galla.common.ApiException;
import app.galla.guestorder.GuestOrderDtos.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** What a guest may order right now, and the checks on a guest's cart. Shared by the table QR page and the restaurant's own ordering link. */
@Component
public class PublicMenus {
  public record Parts(List<PubCategory> categories, List<PubItem> items, List<PubGroup> groups) {}
  private final CatalogService catalog; private final app.galla.menu.MenuPhotoService photos;
  PublicMenus(CatalogService catalog, app.galla.menu.MenuPhotoService photos) { this.catalog = catalog; this.photos = photos; }

  public Parts build(UUID tenant, UUID outlet) {
    var pos = catalog.pos(tenant, outlet);
    var served = new HashSet<UUID>(); var cats = new ArrayList<PubCategory>();
    for (var k : pos.categories()) if (k.servedNow()) { served.add(k.id()); cats.add(new PubCategory(k.id(), k.name())); }
    var items = new ArrayList<PubItem>(); var groupIds = new HashSet<UUID>();
    var pics = new java.util.HashMap<UUID, Long>(); for (var r : photos.refs(tenant, outlet)) pics.put(r.itemId(), r.version());
    for (var i : pos.items()) {
      if (!i.available() || !served.contains(i.categoryId())) continue;
      var vs = i.variants().stream().filter(v -> v.active()).map(v -> new PubVariant(v.id(), v.name(), v.price())).toList();
      items.add(new PubItem(i.id(), i.categoryId(), i.name(), i.basePrice(), i.foodType(), vs, i.groupIds(), pics.containsKey(i.id()) ? "/api/v1/public/menu-photos/" + i.id() + "?v=" + pics.get(i.id()) : null, i.description())); groupIds.addAll(i.groupIds());
    }
    var groups = pos.groups().stream().filter(g -> g.active() && groupIds.contains(g.id()))
        .map(g -> new PubGroup(g.id(), g.name(), g.minSelect(), g.maxSelect(), g.modifiers().stream().filter(m -> m.active()).map(m -> new PubModifier(m.id(), m.name(), m.price())).toList())).toList();
    return new Parts(cats, items, groups);
  }

  private static ApiException unavailable(String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "ITEM_UNAVAILABLE", msg); }

  /** Checks every line against what can be ordered now and returns clean lines. Throws a 422 the guest can read. */
  public List<LineIn> check(Parts menu, List<LineIn> in) {
    var items = new HashMap<UUID, PubItem>(); for (var i : menu.items()) items.put(i.id(), i);
    var groupMods = new HashMap<UUID, Set<UUID>>(); for (var g : menu.groups()) groupMods.put(g.id(), new HashSet<>(g.modifiers().stream().map(PubModifier::id).toList()));
    var lines = new ArrayList<LineIn>();
    for (var l : in) {
      var item = items.get(l.menuItemId());
      if (item == null) throw unavailable("One of the items is not available now. Please open the menu again.");
      if (Integer.parseInt(l.quantity()) < 1) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "QUANTITY_INVALID", "Quantity must be at least 1");
      if (!item.variants().isEmpty() && l.variantId() == null) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VARIANT_REQUIRED", "Choose a size for " + item.name());
      if (l.variantId() != null && item.variants().stream().noneMatch(v -> v.id().equals(l.variantId()))) throw unavailable("That size is not available now. Please open the menu again.");
      var mods = l.modifierIds() == null ? List.<UUID>of() : l.modifierIds();
      Set<UUID> allowed = new HashSet<>(); for (var gid : item.groupIds()) allowed.addAll(groupMods.getOrDefault(gid, Set.of()));
      if (!allowed.containsAll(mods)) throw unavailable("An add-on is not available now. Please open the menu again.");
      lines.add(new LineIn(l.menuItemId(), l.variantId(), mods.isEmpty() ? null : mods, l.quantity(), l.notes() == null || l.notes().isBlank() ? null : l.notes().trim()));
    }
    return lines;
  }

  /** Menu-price total of checked lines (size price replaces the base price, add-ons are added). The bill made by the staff is the final amount. */
  public BigDecimal estimate(Parts menu, List<LineIn> lines) {
    var items = new HashMap<UUID, PubItem>(); for (var i : menu.items()) items.put(i.id(), i);
    var mods = new HashMap<UUID, BigDecimal>(); for (var g : menu.groups()) for (var m : g.modifiers()) mods.put(m.id(), new BigDecimal(m.price()));
    var total = BigDecimal.ZERO;
    for (var l : lines) {
      var item = items.get(l.menuItemId()); var unit = new BigDecimal(item.price());
      if (l.variantId() != null) for (var v : item.variants()) if (v.id().equals(l.variantId())) unit = new BigDecimal(v.price());
      if (l.modifierIds() != null) for (var m : l.modifierIds()) unit = unit.add(mods.getOrDefault(m, BigDecimal.ZERO));
      total = total.add(unit.multiply(new BigDecimal(l.quantity())));
    }
    return total.setScale(2, java.math.RoundingMode.HALF_UP);
  }
}
