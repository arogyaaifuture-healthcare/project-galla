package app.galla.catalog;
import app.galla.catalog.CatalogDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Thin adapter: tax/station assignment, variants, modifier groups, the POS snapshot (ETag) and CSV import. Writes are owner/manager only. */
@RestController @RequestMapping("/api/v1")
public class CatalogController {
  private static final String WRITE = "hasAnyRole('OWNER','MANAGER')";
  private final CatalogService svc;
  public CatalogController(CatalogService svc) { this.svc = svc; }
  private static UUID tenant() { return CurrentUser.get().tenantId(); }

  @RequiresActiveSubscription @PutMapping("/menu/items/{id}/assignment") @PreAuthorize(WRITE)
  AssignView assign(@PathVariable UUID id, @Valid @RequestBody AssignIn in) { var c = CurrentUser.get(); return svc.assign(c.tenantId(), c.userId(), id, in); }
  @GetMapping("/menu/items/{id}/combo") ComboView combo(@PathVariable UUID id) { return svc.combo(tenant(), id); }
  @RequiresActiveSubscription @PutMapping("/menu/items/{id}/combo") @PreAuthorize(WRITE)
  ComboView saveCombo(@PathVariable UUID id, @Valid @RequestBody ComboIn in) { var c = CurrentUser.get(); return svc.saveCombo(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @DeleteMapping("/menu/items/{id}/combo") @PreAuthorize(WRITE)
  ComboView clearCombo(@PathVariable UUID id) { var c = CurrentUser.get(); return svc.clearCombo(c.tenantId(), c.userId(), id); }
  @RequiresActiveSubscription @PutMapping("/menu/items/{id}/barcode") @PreAuthorize(WRITE)
  BarcodeView barcode(@PathVariable UUID id, @Valid @RequestBody BarcodeIn in) { var c = CurrentUser.get(); return svc.setBarcode(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @PutMapping("/menu/items/{id}/packaging") @PreAuthorize(WRITE)
  PackagingView packaging(@PathVariable UUID id, @Valid @RequestBody PackagingIn in) { var c = CurrentUser.get(); return svc.setPackaging(c.tenantId(), c.userId(), id, in); }
  @GetMapping("/menu/items/{id}/variants") List<VariantView> variants(@PathVariable UUID id) { return svc.variants(tenant(), id); }
  @RequiresActiveSubscription @PostMapping("/menu/items/{id}/variants") @PreAuthorize(WRITE) @ResponseStatus(HttpStatus.CREATED)
  VariantView addVariant(@PathVariable UUID id, @Valid @RequestBody VariantIn in) { var c = CurrentUser.get(); return svc.addVariant(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @PatchMapping("/menu/variants/{id}") @PreAuthorize(WRITE)
  VariantView patchVariant(@PathVariable UUID id, @Valid @RequestBody VariantPatch p) { var c = CurrentUser.get(); return svc.updateVariant(c.tenantId(), c.userId(), id, p); }

  @GetMapping("/modifier-groups") List<GroupView> groups(@RequestParam UUID outletId) { return svc.groups(tenant(), outletId); }
  @RequiresActiveSubscription @PostMapping("/modifier-groups") @PreAuthorize(WRITE) @ResponseStatus(HttpStatus.CREATED)
  GroupView createGroup(@Valid @RequestBody GroupIn in) { var c = CurrentUser.get(); return svc.createGroup(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PatchMapping("/modifier-groups/{id}") @PreAuthorize(WRITE)
  GroupView patchGroup(@PathVariable UUID id, @Valid @RequestBody GroupPatch p) { var c = CurrentUser.get(); return svc.updateGroup(c.tenantId(), c.userId(), id, p); }
  @RequiresActiveSubscription @PostMapping("/modifier-groups/{id}/modifiers") @PreAuthorize(WRITE) @ResponseStatus(HttpStatus.CREATED)
  GroupView addModifier(@PathVariable UUID id, @Valid @RequestBody ModifierIn in) { var c = CurrentUser.get(); return svc.addModifier(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @PatchMapping("/modifiers/{id}") @PreAuthorize(WRITE)
  GroupView patchModifier(@PathVariable UUID id, @Valid @RequestBody ModifierPatch p) { var c = CurrentUser.get(); return svc.updateModifier(c.tenantId(), c.userId(), id, p); }
  @RequiresActiveSubscription @PutMapping("/menu/items/{id}/modifier-groups") @PreAuthorize(WRITE) @ResponseStatus(HttpStatus.NO_CONTENT)
  void setGroups(@PathVariable UUID id, @Valid @RequestBody ItemGroupsIn in) { var c = CurrentUser.get(); svc.setItemGroups(c.tenantId(), c.userId(), id, in); }

  /** 304 when the caller's If-None-Match equals the current ETag; the order screen polls this cheaply. */
  @GetMapping("/catalog/pos")
  ResponseEntity<PosCatalog> pos(@RequestParam UUID outletId, @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) {
    var cat = svc.pos(tenant(), outletId);
    var ok = ResponseEntity.ok().eTag(cat.etag()).cacheControl(CacheControl.noCache().cachePrivate());
    if (ifNoneMatch != null && ifNoneMatch.contains(cat.etag())) return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(cat.etag()).build();
    return ok.body(cat);
  }

  @RequiresActiveSubscription @PostMapping("/menu/import") @PreAuthorize(WRITE)
  ImportResult importCsv(@RequestParam UUID outletId, @Valid @RequestBody ImportIn in) { var c = CurrentUser.get(); return svc.importCsv(c.tenantId(), c.userId(), outletId, in); }
}
