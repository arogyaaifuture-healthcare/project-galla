package app.galla.insights;
import app.galla.insights.MenuReaderDtos.*;
import java.util.UUID;
public interface MenuReaderService {
  boolean available();
  MenuDraft read(UUID tenant, UUID user, MenuReadIn in);
}
