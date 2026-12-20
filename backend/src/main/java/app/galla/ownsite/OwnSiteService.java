package app.galla.ownsite;

import app.galla.ownsite.OwnSiteDtos.*;
import java.util.List;
import java.util.UUID;

public interface OwnSiteService {
  // the guest's side: no sign-in, the page name (slug) is the key
  OwnPublicPage page(String slug, String caller);
  OwnOrderView submit(String slug, OwnOrderIn in, String caller);
  OwnOrderView status(String slug, UUID id, String caller);
  // the staff side
  List<OwnPending> pending(UUID tenant, UUID outlet);
  OwnOrderView accept(UUID tenant, UUID user, UUID id);
  void reject(UUID tenant, UUID user, UUID id, String reason);
  // the owner's settings
  OwnPageView settings(UUID tenant, UUID outlet);
  OwnPageView saveSettings(UUID tenant, UUID user, UUID outlet, OwnPageIn in);
}
