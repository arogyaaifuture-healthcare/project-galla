package app.galla.menu;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultMenuPhotoService implements MenuPhotoService {
  private final MenuPhotoRepository repo; private final AuditLog audit;
  DefaultMenuPhotoService(MenuPhotoRepository repo, AuditLog audit) { this.repo = repo; this.audit = audit; }

  @Override @Transactional public void save(UUID t, UUID u, UUID item, String contentType, byte[] data) {
    if (!repo.itemExists(t, item)) throw ApiException.notFound("Dish");
    if (data == null || data.length < 100) throw bad("PHOTO_EMPTY", "The picture is empty. Choose another one.");
    if (data.length > MAX_BYTES) throw bad("PHOTO_TOO_BIG", "The picture is too big. Use one under 400 KB; the app shrinks pictures for you.");
    var type = sniff(data);
    if (type == null || !type.equals(contentType)) throw bad("PHOTO_TYPE", "Use a JPEG, PNG or WebP picture.");
    repo.save(t, item, type, data);
    audit.record(AuditEvent.tenantUser(t, u, "MENU_PHOTO_SET", "menu_item", item, Map.of("bytes", data.length)));
  }
  @Override @Transactional public void remove(UUID t, UUID u, UUID item) {
    if (!repo.itemExists(t, item)) throw ApiException.notFound("Dish");
    if (repo.remove(t, item)) audit.record(AuditEvent.tenantUser(t, u, "MENU_PHOTO_REMOVED", "menu_item", item, Map.of()));
  }
  @Override public List<MenuPhotoRef> refs(UUID t, UUID o) { return repo.refs(t, o).stream().map(r -> new MenuPhotoRef(r.itemId(), r.version())).toList(); }
  @Override public Optional<Image> image(UUID item) { return repo.find(item).map(p -> new Image(p.contentType(), p.data())); }

  /** The real type from the first bytes, so a renamed file is not stored as a picture. */
  static String sniff(byte[] d) {
    if (d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) return "image/jpeg";
    if (d.length > 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') return "image/png";
    if (d.length > 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F' && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') return "image/webp";
    return null;
  }
  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
}
