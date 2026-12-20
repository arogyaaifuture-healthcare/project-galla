package app.galla.ownsite;

import app.galla.ownsite.OwnSiteDtos.*;
import java.util.List;
import java.util.UUID;

public interface OwnSiteService {
  // the guest's side: no sign-in, the page name (slug) is the key
  PublicPage page(String slug, String caller);
  OrderView submit(String slug, OrderIn in, String caller);
  OrderView status(String slug, UUID id, String caller);
  // the staff side
  List<Pending> pending(UUID tenant, UUID outlet);
  OrderView accept(UUID tenant, UUID user, UUID id);
  void reject(UUID tenant, UUID user, UUID id, String reason);
  // the owner's settings
  PageView settings(UUID tenant, UUID outlet);
  PageView saveSettings(UUID tenant, UUID user, UUID outlet, PageIn in);
}
