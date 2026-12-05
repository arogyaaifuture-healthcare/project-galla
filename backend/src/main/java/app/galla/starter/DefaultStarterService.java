package app.galla.starter;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.starter.StarterDtos.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultStarterService implements StarterService {
  private final StarterRepository repo; private final StarterMenus menus; private final AuditLog audit;
  DefaultStarterService(StarterRepository repo, StarterMenus menus, AuditLog audit) { this.repo = repo; this.menus = menus; this.audit = audit; }

  @Override public List<TemplateView> templates() {
    return menus.all().stream().map(t -> new TemplateView(t.key(), t.title(), t.description(), t.note(), t.categories().size(),
        t.categories().stream().mapToInt(c -> c.items().size()).sum(), t.categories().stream().map(TemplateCategory::name).toList())).toList();
  }

  @Override @Transactional public ApplyResult apply(UUID t, UUID user, UUID outlet, String key) {
    var tpl = menus.byKey(key).orElseThrow(() -> ApiException.notFound("Starter menu"));
    if (!repo.outletBelongsToTenant(t, outlet)) throw ApiException.notFound("Outlet");
    int cats = 0, created = 0, skipped = 0, order = 0;
    for (var c : tpl.categories()) {
      var existing = repo.categoryByName(t, outlet, c.name());
      UUID cid; if (existing.isPresent()) cid = existing.get(); else { cid = repo.createCategory(t, outlet, c.name(), order * 10); cats++; }
      order++; int pos = 0;
      for (var it : c.items()) {
        pos++;
        if (repo.itemExists(t, outlet, cid, it.name())) { skipped++; continue; }
        if (it.sizes().isEmpty()) repo.insertItem(t, outlet, cid, it.name(), it.description(), new BigDecimal(it.price()), it.foodType(), pos * 10);
        else {
          var lowest = it.sizes().stream().map(s -> new BigDecimal(s.price())).min(BigDecimal::compareTo).orElseThrow();
          var item = repo.insertItem(t, outlet, cid, it.name(), it.description(), lowest, it.foodType(), pos * 10);
          int s = 0; for (var sz : it.sizes()) repo.insertVariant(t, item, sz.name(), new BigDecimal(sz.price()), s++);
        }
        created++;
      }
    }
    audit.record(AuditEvent.tenantUser(t, user, "STARTER_MENU_APPLIED", "outlet", outlet, Map.of("menu", key, "categoriesCreated", cats, "itemsCreated", created, "itemsSkipped", skipped)));
    return new ApplyResult(key, cats, created, skipped);
  }
}
