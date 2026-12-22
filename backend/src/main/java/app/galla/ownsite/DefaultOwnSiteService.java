package app.galla.ownsite;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.delivery.DeliveryDtos.DeliveryIn;
import app.galla.delivery.DeliveryService;
import app.galla.guestorder.GuestOrderDtos.GuestLine;
import app.galla.guestorder.GuestOrderRateLimit;
import app.galla.guestorder.GuestOrderRepository;
import app.galla.guestorder.PublicMenus;
import app.galla.ordering.OrderDtos.ItemIn;
import app.galla.ordering.OrderService;
import app.galla.ownsite.OwnSiteDtos.*;
import app.galla.ownsite.OwnSiteRepository.Ctx;
import app.galla.subscription.SubscriptionService;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultOwnSiteService implements OwnSiteService {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final Set<String> RESERVED = Set.of("admin", "api", "app", "assets", "login", "order", "orders", "public", "static", "support", "www", "galla");
  static final int MAX_PENDING = 25;
  private final OwnSiteRepository repo; private final PublicMenus menus; private final GuestOrderRepository names; private final OrderService orders; private final DeliveryService delivery;
  private final SubscriptionService subs; private final GuestOrderRateLimit limit; private final AuditLog audit; private final Clock clock;

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DefaultOwnSiteService.class);
  private final org.springframework.transaction.support.TransactionTemplate nested;
  DefaultOwnSiteService(OwnSiteRepository repo, PublicMenus menus, GuestOrderRepository names, OrderService orders, DeliveryService delivery, SubscriptionService subs, GuestOrderRateLimit limit, AuditLog audit, Clock clock, org.springframework.transaction.PlatformTransactionManager tm) {
    this.nested = new org.springframework.transaction.support.TransactionTemplate(tm); this.nested.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_NESTED);
    this.repo = repo; this.menus = menus; this.names = names; this.orders = orders; this.delivery = delivery; this.subs = subs; this.limit = limit; this.audit = audit; this.clock = clock;
  }

  private static ApiException unprocessable(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  /** The page for a slug. A page that is off, unknown or whose restaurant's subscription ended is simply not found. */
  private Ctx ctx(String slug) {
    if (slug == null || slug.length() < 3 || slug.length() > 40) throw ApiException.notFound("Page");
    var c = repo.bySlug(slug).orElseThrow(() -> ApiException.notFound("Page"));
    if (!c.page().enabled() || !subs.access(c.tenantId()).full()) throw ApiException.notFound("Page");
    return c;
  }
  /** Null when orders can be placed now, otherwise the reason to show. */
  private String closedReason(Ctx c) {
    var p = c.page();
    if (p.paused()) return "We are not taking online orders right now. Please try again a little later.";
    if (!p.acceptsTakeaway() && !p.acceptsDelivery()) return "Online ordering is not available right now.";
    if (p.openFrom() != null && p.openTo() != null) {
      var now = LocalTime.now(clock.withZone(ZoneId.of(c.timezone()))); var from = LocalTime.parse(p.openFrom()); var to = LocalTime.parse(p.openTo());
      boolean open = from.isBefore(to) ? !now.isBefore(from) && now.isBefore(to) : !now.isBefore(from) || now.isBefore(to);   // a window past midnight has from after to
      if (!open) return "We take online orders from " + p.openFrom() + " to " + p.openTo() + ".";
    }
    return null;
  }

  @Override public OwnPublicPage page(String slug, String caller) {
    limit.check("ownpage:" + caller, 60, Duration.ofMinutes(1));
    var c = ctx(slug); var m = menus.build(c.tenantId(), c.outletId()); var p = c.page(); var closed = closedReason(c);
    return new OwnPublicPage(c.restaurant(), c.outletName(), closed == null, closed, p.acceptsTakeaway(), p.acceptsDelivery(), p.minOrder(), p.prepMinutes(), p.message(), m.categories(), m.items(), m.groups());
  }

  /** Indian mobile number: 10 digits starting 6 to 9, with an optional +91 or 0 in front. */
  static String phone(String raw) {
    var d = raw == null ? "" : raw.replaceAll("[\\s\\-()]", "");
    if (d.startsWith("+91")) d = d.substring(3); else if (d.startsWith("91") && d.length() == 12) d = d.substring(2); else if (d.startsWith("0") && d.length() == 11) d = d.substring(1);
    if (!d.matches("[6-9][0-9]{9}")) throw unprocessable("BAD_PHONE", "Please enter a 10 digit mobile number");
    return d;
  }
  private static String clean(String s) { return s == null || s.isBlank() ? null : s.trim().replaceAll("\\s+", " "); }

  @Override public OwnOrderView submit(String slug, OwnOrderIn in, String caller) {
    limit.check("ownsubmit:" + caller, 10, Duration.ofMinutes(10));
    var c = ctx(slug);
    if (in.website() != null && !in.website().isBlank()) return new OwnOrderView(UUID.randomUUID(), "PENDING", "Your order was sent.", c.page().prepMinutes(), null);     // a bot filled the hidden field: pretend, store nothing
    var closed = closedReason(c);
    if (closed != null) throw ApiException.conflict("CLOSED", closed);
    boolean delivery = "DELIVERY".equals(in.type());
    if (delivery ? !c.page().acceptsDelivery() : !c.page().acceptsTakeaway()) throw ApiException.conflict("TYPE_NOT_OFFERED", delivery ? "Home delivery is not offered." : "Pickup orders are not offered.");
    var phone = phone(in.phone()); var name = clean(in.name());
    if (name == null) throw unprocessable("NAME_REQUIRED", "Please enter your name");
    limit.check("ownphone:" + c.outletId() + ":" + phone, 5, Duration.ofHours(1));
    var address = clean(in.address());
    if (delivery && (address == null || address.length() < 10)) throw unprocessable("ADDRESS_REQUIRED", "Please enter your full delivery address");
    if (in.key() != null && !in.key().isBlank()) {
      var again = repo.byKey(c.outletId(), in.key().trim());
      if (again.isPresent()) return view(repo.get(again.get()).orElseThrow(), c.page().prepMinutes());       // the same tap sent twice: one order
    }
    if (repo.pendingCount(c.outletId()) >= MAX_PENDING) throw ApiException.conflict("BUSY", "The kitchen is very busy and cannot take more orders just now. Please try again in a few minutes.");
    var parts = menus.build(c.tenantId(), c.outletId());
    var lines = menus.check(parts, in.lines());
    var estimate = menus.estimate(parts, lines); var min = new BigDecimal(c.page().minOrder());
    if (estimate.compareTo(min) < 0) throw unprocessable("MIN_ORDER", "The minimum order is ₹" + min.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + ". Please add something more.");
    var key = in.key() == null || in.key().isBlank() ? null : in.key().trim();
    var id = repo.insert(c.tenantId(), c.outletId(), in.type(), name, phone, delivery ? address : null, clean(in.note()), lines, estimate, key);
    if (c.page().autoAccept()) {
      autoAccept(c, id);
      var now = repo.get(id).orElseThrow();
      if (!"PENDING".equals(now.status())) return view(now, c.page().prepMinutes());
    }
    return new OwnOrderView(id, "PENDING", "Your order was sent. The restaurant will confirm it shortly.", c.page().prepMinutes(), null);
  }

  /** Accepts at once when the owner chose that. Any problem (an item turned off, no open day...) leaves the order waiting for staff, exactly as without this switch. */
  private void autoAccept(Ctx c, UUID id) {
    var owner = repo.ownerUser(c.tenantId()); if (owner.isEmpty()) return;
    try { nested.executeWithoutResult(s -> accept(c.tenantId(), owner.get(), id)); }
    catch (RuntimeException e) { log.warn("Own-link auto-accept left order {} waiting: {}", id, e.getMessage()); }
  }

  private OwnOrderView view(OwnSiteRepository.Row r, int prep) {
    return switch (r.status()) {
      case "ACCEPTED" -> {
        var stage = OwnStage.of(r.orderId() == null ? null : repo.progress(r.orderId()), r.type());
        yield new OwnOrderView(r.id(), "ACCEPTED", OwnStage.message(stage, r.type(), prep), prep, stage);
      }
      case "REJECTED" -> new OwnOrderView(r.id(), "REJECTED", "Sorry, the restaurant could not take this order. Please call them.", prep, null);
      default -> new OwnOrderView(r.id(), "PENDING", "Waiting for the restaurant to confirm your order.", prep, null);
    };
  }
  @Override public OwnOrderView status(String slug, UUID id, String caller) {
    limit.check("ownstatus:" + caller, 120, Duration.ofMinutes(1));
    var c = ctx(slug);
    var r = repo.get(id).filter(x -> x.outletId().equals(c.outletId())).orElseThrow(() -> ApiException.notFound("Order"));
    return view(r, c.page().prepMinutes());
  }

  @Override public List<OwnPending> pending(UUID t, UUID outlet) {
    var rows = repo.pending(t, outlet);
    var itemIds = new HashSet<UUID>(); var varIds = new HashSet<UUID>();
    for (var g : rows) for (var l : g.lines()) { itemIds.add(l.menuItemId()); if (l.variantId() != null) varIds.add(l.variantId()); }
    var itemNames = names.itemNames(t, itemIds); var variantNames = names.variantNames(t, varIds);
    return rows.stream().map(r -> new OwnPending(r.id(), r.type(), r.name(), r.phone(), r.address(), r.note(), r.estimate().setScale(2).toPlainString(), r.createdAt(),
        r.lines().stream().map(l -> new GuestLine(itemNames.getOrDefault(l.menuItemId(), "?"), l.variantId() == null ? null : variantNames.get(l.variantId()), l.quantity(), l.notes())).toList())).toList();
  }

  @Override @Transactional public OwnOrderView accept(UUID t, UUID user, UUID id) {
    var r = repo.lock(t, id).orElseThrow(() -> ApiException.notFound("Order"));
    if (!"PENDING".equals(r.status())) throw ApiException.conflict("ALREADY_DECIDED", "This order was already " + ("REJECTED".equals(r.status()) ? "turned down" : "accepted"));
    var notes = ("Own link: " + r.name() + " " + r.phone() + (r.note() == null ? "" : " | " + r.note())); if (notes.length() > 300) notes = notes.substring(0, 300);
    var order = orders.create(t, user, new app.galla.ordering.OrderDtos.OrderIn(r.outletId(), r.type(), null, null, notes)).order().id();
    for (var l : r.lines())
      orders.addItem(t, user, order, new ItemIn(l.menuItemId(), l.variantId(), l.quantity(), l.notes(), l.modifierIds() == null || l.modifierIds().isEmpty() ? null : l.modifierIds()));
    orders.sendToKitchen(t, user, order);
    if ("DELIVERY".equals(r.type())) delivery.saveForOrder(t, user, order, new DeliveryIn(r.name(), r.phone(), r.address(), null, null));
    repo.stampSource(t, order);
    if (!repo.decide(id, "ACCEPTED", order, user, null)) throw ApiException.conflict("ALREADY_DECIDED", "This order was just decided by someone else");
    audit.record(AuditEvent.tenantUser(t, user, "OWN_SITE_ORDER_ACCEPTED", "own_site_order", id, Map.of("orderId", order.toString(), "type", r.type(), "lines", r.lines().size())));
    return new OwnOrderView(id, "ACCEPTED", "Accepted", 0, "ACCEPTED");
  }

  @Override @Transactional public void reject(UUID t, UUID user, UUID id, String reason) {
    var r = repo.lock(t, id).orElseThrow(() -> ApiException.notFound("Order"));
    if (!"PENDING".equals(r.status())) throw ApiException.conflict("ALREADY_DECIDED", "This order was already decided");
    repo.decide(id, "REJECTED", null, user, reason.trim());
    audit.record(AuditEvent.tenantUser(t, user, "OWN_SITE_ORDER_REJECTED", "own_site_order", id, Map.of("reason", reason.trim())));
  }

  @Override public OwnPageView settings(UUID t, UUID outlet) {
    if (repo.restaurantName(t, outlet) == null) throw ApiException.notFound("Outlet");
    return repo.page(t, outlet).orElse(new OwnPageView("", false, true, false, "0.00", 30, null, null, false, null, false));
  }

  static String slugify(String name) {
    var s = name.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    if (s.length() > 30) s = s.substring(0, 30).replaceAll("-+$", "");
    return s.length() < 3 ? "restaurant" : s;
  }
  @Override @Transactional public OwnPageView saveSettings(UUID t, UUID user, UUID outlet, OwnPageIn in) {
    var restaurant = repo.restaurantName(t, outlet); if (restaurant == null) throw ApiException.notFound("Outlet");
    var current = repo.page(t, outlet);
    String slug = in.slug() != null ? in.slug() : current.map(OwnPageView::slug).orElse(null);
    if (slug == null) {                                    // first time: suggest one from the restaurant's name and make it unique
      var base = slugify(restaurant); slug = base;
      for (int i = 0; i < 20 && repo.slugTaken(slug, outlet); i++) slug = base + "-" + Integer.toString(RANDOM.nextInt(36 * 36 * 36 * 36), 36);
    }
    if (RESERVED.contains(slug)) throw unprocessable("SLUG_RESERVED", "That name is kept for Galla. Please choose another.");
    if (repo.slugTaken(slug, outlet)) throw ApiException.conflict("SLUG_TAKEN", "That link name is already used by another restaurant. Please choose another.");
    if ((in.openFrom() == null) != (in.openTo() == null)) throw unprocessable("HOURS_INCOMPLETE", "Give both the opening and the closing time, or neither");
    if (in.openFrom() != null && in.openFrom().equals(in.openTo())) throw unprocessable("HOURS_INVALID", "Opening and closing time cannot be the same");
    if (in.enabled() && !in.acceptsTakeaway() && !in.acceptsDelivery()) throw unprocessable("NO_TYPE", "Turn on pickup, delivery or both");
    var min = new BigDecimal(in.minOrder()).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    var view = new OwnPageView(slug, in.enabled(), in.acceptsTakeaway(), in.acceptsDelivery(), min, in.prepMinutes(), in.openFrom(), in.openTo(), in.paused(), in.message() == null || in.message().isBlank() ? null : in.message().trim(),
        in.autoAccept() != null ? in.autoAccept() : current.map(OwnPageView::autoAccept).orElse(false));
    repo.savePage(t, outlet, user, view);
    audit.record(AuditEvent.tenantUser(t, user, "OWN_ORDERING_PAGE_CHANGED", "outlet", outlet, Map.of("slug", slug, "enabled", in.enabled(), "paused", in.paused(), "autoAccept", view.autoAccept())));
    return view;
  }
}
