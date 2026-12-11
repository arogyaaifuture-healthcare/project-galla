package app.galla.whatsapp;

import app.galla.whatsapp.WhatsappDtos.*;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Storage port for share links and customer consent. */
public interface ShareRepository {
  Optional<OutletFacts> outletOfBill(UUID tenant, UUID bill);
  Optional<OutletFacts> outlet(UUID tenant, UUID outlet);
  UUID insertLink(UUID tenant, UUID bill, String tokenHash, Instant expiresAt, UUID user);
  int revokeLinks(UUID tenant, UUID bill, Instant now);
  Optional<LinkInfo> findLink(String tokenHash);
  void touchLink(UUID id, Instant now);
  /** The newest consent for this number and purpose, or empty when none was ever recorded. */
  Optional<String> newestConsent(UUID tenant, String phoneE164, String purpose);
  void insertConsent(UUID tenant, UUID outlet, String phoneE164, String purpose, String status, String method, String statement, UUID user);
}
