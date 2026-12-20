package app.galla.guestorder;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.guestorder.GuestOrderDtos.*;
import app.galla.guestorder.GuestOrderRepository.TableCtx;
import app.galla.subscription.SubscriptionService;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultGuestOrderService implements GuestOrderService {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String OFF = "Ordering from the table is not available right now. Please ask the staff.";
  private final GuestOrderRepository repo; private final PublicMenus menus; private final SubscriptionService subs; private final GuestOrderAcceptor acceptor; private final GuestOrderRateLimit limit; private final AuditLog audit;
  DefaultGuestOrderService(GuestOrderRepository repo, PublicMenus menus, SubscriptionService subs, GuestOrderAcceptor acceptor, GuestOrderRateLimit limit, AuditLog audit) {
    this.repo = repo; this.menus = menus; this.subs = subs; this.acceptor = acceptor; this.limit = limit; this.audit = audit;
  }

  private TableCtx ctx(String token) {
    if (token == null || token.length() < 16 || token.length() > 64) throw ApiException.notFound("Table");
    var c = repo.byToken(token).orElseThrow(() -> ApiException.notFound("Table"));
    if (!c.tableActive() || "OFF".equals(c.mode()) || !subs.access(c.tenantId()).full()) throw ApiException.conflict("QR_ORDERING_OFF", OFF);
    return c;
  }

  @Override public PublicMenu menu(String token, String caller) {
    limit.check("menu:" + caller, 60, Duration.ofMinutes(1));
    var c = ctx(token);
    var m = menus.build(c.tenantId(), c.outletId());
    return new PublicMenu(c.restaurant(), c.outletName(), c.tableName(), c.mode(), m.categories(), m.items(), m.groups());
  }

  @Override public GuestOrderView submit(String token, GuestIn in, String caller) {
    limit.check("submit:" + caller, 12, Duration.ofMinutes(10));
    var c = ctx(token);
    limit.check("table:" + c.tableId(), 8, Duration.ofMinutes(10));
    if (repo.pendingFor(c.tableId()) >= 3) throw ApiException.conflict("TOO_MANY_PENDING", "Your earlier orders are still waiting for the staff. Please wait a moment.");
    var lines = menus.check(menus.build(c.tenantId(), c.outletId()), in.lines());
    var name = in.guestName() == null || in.guestName().isBlank() ? null : in.guestName().trim();
    var note = in.note() == null || in.note().isBlank() ? null : in.note().trim();
    var id = repo.insert(c.tenantId(), c.outletId(), c.tableId(), name, note, lines);
    if ("AUTO".equals(c.mode())) {
      var actor = repo.tenantOwner(c.tenantId());
      if (actor.isPresent()) {
        try { acceptor.accept(c.tenantId(), id, actor.get(), true); return new GuestOrderView(id, "AUTO_ACCEPTED", "Your order is in the kitchen."); }
        catch (ApiException e) { /* the staff will see it and accept it by hand */ }
      }
    }
    return new GuestOrderView(id, "PENDING", "Your order was sent. The staff will accept it in a moment.");
  }

  @Override public GuestOrderView status(String token, UUID id, String caller) {
    limit.check("status:" + caller, 120, Duration.ofMinutes(1));
    if (token == null || token.length() < 16 || token.length() > 64) throw ApiException.notFound("Table");
    var c = repo.byToken(token).orElseThrow(() -> ApiException.notFound("Table"));
    var g = repo.get(id).filter(x -> x.tableId().equals(c.tableId())).orElseThrow(() -> ApiException.notFound("Order"));
    return view(g.id(), g.status());
  }
  private static GuestOrderView view(UUID id, String status) {
    return switch (status) {
      case "PENDING" -> new GuestOrderView(id, status, "Waiting for the staff to accept your order.");
      case "REJECTED" -> new GuestOrderView(id, status, "Sorry, the staff could not take this order. Please speak to them.");
      default -> new GuestOrderView(id, status, "Your order is in the kitchen.");
    };
  }

  @Override public List<PendingView> pending(UUID t, UUID outlet) {
    var rows = repo.pending(t, outlet);
    var itemIds = new HashSet<UUID>(); var varIds = new HashSet<UUID>();
    for (var g : rows) for (var l : g.lines()) { itemIds.add(l.menuItemId()); if (l.variantId() != null) varIds.add(l.variantId()); }
    var names = repo.itemNames(t, itemIds); var vnames = repo.variantNames(t, varIds);
    var tableNames = new HashMap<UUID, String>();
    var out = new ArrayList<PendingView>();
    for (var g : rows) {
      var tn = tableNames.computeIfAbsent(g.tableId(), k -> repo.byTable(t, k).map(TableCtx::tableName).orElse("?"));
      out.add(new PendingView(g.id(), g.tableId(), tn, g.guestName(), g.note(), g.createdAt(),
          g.lines().stream().map(l -> new GuestLine(names.getOrDefault(l.menuItemId(), "?"), l.variantId() == null ? null : vnames.get(l.variantId()), l.quantity(), l.notes())).toList()));
    }
    return out;
  }

  @Override public GuestOrderView accept(UUID t, UUID user, UUID id) { acceptor.accept(t, id, user, false); return view(id, "ACCEPTED"); }
  @Override @Transactional public void reject(UUID t, UUID user, UUID id, String reason) {
    var g = repo.lock(t, id).orElseThrow(() -> ApiException.notFound("Guest order"));
    if (!"PENDING".equals(g.status())) throw ApiException.conflict("ALREADY_DECIDED", "This order was already decided");
    repo.decide(id, "REJECTED", null, user, reason.trim());
    audit.record(AuditEvent.tenantUser(t, user, "GUEST_ORDER_REJECTED", "guest_order", id, Map.of("reason", reason.trim())));
  }

  @Override public ModeView mode(UUID t, UUID outlet) { return new ModeView(repo.mode(t, outlet).orElseThrow(() -> ApiException.notFound("Outlet"))); }
  @Override @Transactional public ModeView setMode(UUID t, UUID user, UUID outlet, String mode) {
    repo.mode(t, outlet).orElseThrow(() -> ApiException.notFound("Outlet"));
    repo.setMode(t, outlet, mode);
    audit.record(AuditEvent.tenantUser(t, user, "QR_ORDERING_MODE_CHANGED", "outlet", outlet, Map.of("mode", mode)));
    return new ModeView(mode);
  }
  @Override public List<TableQr> tables(UUID t, UUID outlet) { return repo.tables(t, outlet); }
  @Override @Transactional public TableQr newCode(UUID t, UUID user, UUID table) {
    var c = repo.byTable(t, table).orElseThrow(() -> ApiException.notFound("Table"));
    var bytes = new byte[18]; RANDOM.nextBytes(bytes);
    var token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    repo.setToken(t, table, token);
    audit.record(AuditEvent.tenantUser(t, user, "TABLE_QR_CREATED", "table", table, Map.of("table", c.tableName())));
    return new TableQr(table, c.tableName(), token);
  }
}
