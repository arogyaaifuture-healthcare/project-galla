package app.galla.menu;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port for dish pictures. */
interface MenuPhotoRepository {
  record Photo(String contentType, byte[] data, long version) {}
  record Ref(UUID itemId, long version) {}
  boolean itemExists(UUID tenant, UUID item);
  void save(UUID tenant, UUID item, String contentType, byte[] data);
  boolean remove(UUID tenant, UUID item);
  Optional<Photo> find(UUID item);
  List<Ref> refs(UUID tenant, UUID outlet);
}
