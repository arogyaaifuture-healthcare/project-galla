package app.galla.starter;
import app.galla.starter.StarterDtos.*;
import java.util.List;
import java.util.UUID;

public interface StarterService {
  List<TemplateView> templates();
  /** Copies a ready-made menu into the outlet as ordinary items. Existing items are left exactly as they are. */
  ApplyResult apply(UUID tenant, UUID user, UUID outlet, String key);
}
