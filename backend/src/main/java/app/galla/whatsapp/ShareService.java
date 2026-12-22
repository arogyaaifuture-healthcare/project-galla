package app.galla.whatsapp;

import app.galla.whatsapp.WhatsappDtos.*;
import java.util.UUID;

public interface ShareService {
  /** Makes a link to the public bill page; with a phone it also checks or records the customer's WhatsApp consent. */
  ShareOut createLink(UUID tenant, UUID user, UUID bill, ShareIn in);
  void revokeLinks(UUID tenant, UUID user, UUID bill);
  /** What the customer's phone may see, or a 410 BILL_LINK_EXPIRED that looks the same for unknown, expired and revoked links. */
  PublicBill publicBill(String token);
  /** Resolves a public bill link like publicBill does (410 when unknown, expired or revoked) but returns only the ids. */
  BillTarget target(String token);
  ConsentView consent(UUID tenant, UUID outlet, String phone);
  ConsentView recordConsent(UUID tenant, UUID user, UUID outlet, ConsentIn in);
}
