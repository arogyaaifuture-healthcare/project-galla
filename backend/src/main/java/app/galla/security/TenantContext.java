package app.galla.security;

import java.util.UUID;

/**
 * The tenant of the current request, taken from the verified JWT (never from the request body or a header).
 * Every repository call receives this tenant id explicitly; this is the one place services read it from.
 */
public final class TenantContext {
  private TenantContext() {}
  public static UUID tenantId() { return CurrentUser.get().tenantId(); }
  public static UUID userId() { return CurrentUser.get().userId(); }
}
