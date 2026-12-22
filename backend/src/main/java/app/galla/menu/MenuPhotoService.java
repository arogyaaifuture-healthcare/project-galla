package app.galla.menu;

import java.util.List;
import java.util.UUID;

/** One small picture per dish: set, remove, and read for the guest pages. */
public interface MenuPhotoService {
  record MenuPhotoRef(UUID itemId, long version) {}
  record Image(String contentType, byte[] data) {}
  int MAX_BYTES = 400_000;
  /** Replaces the picture. Accepts JPEG, PNG or WebP up to 400 KB; 422 for anything else, 404 for another restaurant's dish. */
  void save(UUID tenant, UUID user, UUID item, String contentType, byte[] data);
  void remove(UUID tenant, UUID user, UUID item);
  /** Dishes of the outlet that have a picture, with a version number that changes when the picture does. */
  List<MenuPhotoRef> refs(UUID tenant, UUID outlet);
  /** For the public pages; empty when there is no picture. */
  java.util.Optional<Image> image(UUID item);
}
