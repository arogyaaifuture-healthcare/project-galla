package app.galla.menu;

import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Dish pictures: owners and managers set them; the public pages read them by dish id (the id is not guessable and the picture is on the public menu anyway). */
@RestController @RequestMapping("/api/v1")
public class MenuPhotoController {
  private static final String WRITE = "hasAnyRole('OWNER','MANAGER')";
  private final MenuPhotoService photos;
  public MenuPhotoController(MenuPhotoService photos) { this.photos = photos; }

  @RequiresActiveSubscription @PutMapping(value = "/menu/items/{id}/photo", consumes = {"image/jpeg", "image/png", "image/webp"}) @PreAuthorize(WRITE)
  void set(@PathVariable UUID id, @RequestHeader("Content-Type") String type, @RequestBody byte[] data) {
    var c = CurrentUser.get(); var mt = MediaType.parseMediaType(type);   // browsers send the bare type; some clients add ;charset=
    photos.save(c.tenantId(), c.userId(), id, mt.getType() + "/" + mt.getSubtype(), data);
  }
  @RequiresActiveSubscription @DeleteMapping("/menu/items/{id}/photo") @PreAuthorize(WRITE)
  void remove(@PathVariable UUID id) { var c = CurrentUser.get(); photos.remove(c.tenantId(), c.userId(), id); }
  @GetMapping("/menu/photos") List<MenuPhotoService.MenuPhotoRef> list(@RequestParam UUID outletId) { return photos.refs(CurrentUser.get().tenantId(), outletId); }

  @GetMapping("/public/menu-photos/{id}")
  ResponseEntity<byte[]> publicPhoto(@PathVariable UUID id) {
    return photos.image(id).map(i -> ResponseEntity.ok().contentType(MediaType.parseMediaType(i.contentType())).cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic()).body(i.data()))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }
}
