package app.galla.centralmenu;
import app.galla.centralmenu.CentralMenuDtos.*;
import java.util.List;
import java.util.UUID;

/** Owner-only: copy one outlet's menu to the other outlets of the same restaurant, remember what each outlet changed itself, and keep a history. */
public interface CentralMenuService {
  CentralPublishResult preview(UUID tenant, CentralPublishIn in);
  CentralPublishResult publish(UUID tenant, UUID user, CentralPublishIn in);
  List<CentralRunView> runs(UUID tenant);
  List<CentralOverrideView> overrides(UUID tenant, UUID outlet);
  CentralCounts reset(UUID tenant, UUID user, UUID item);
}
