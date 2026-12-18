package app.galla.whatsapp;

import app.galla.whatsapp.WhatsappDtos.ShareIn;
import app.galla.whatsapp.WhatsappMessageRepository.Row;
import java.util.List;
import java.util.UUID;

/** Automatic WhatsApp bills (H7). Off unless the server has Meta credentials and the outlet switch is on. */
public interface WhatsappSendService {
  record Availability(boolean available, boolean autoSend) {}
  record Queued(UUID id, String status, String phoneMasked) {}
  record AutoIn(boolean enabled) {}
  /** Checks the number and the guest's consent, makes the bill link and queues the message. */
  Queued queue(UUID tenant, UUID user, UUID bill, ShareIn in);
  List<Row> forBill(UUID tenant, UUID bill);
  Availability availability(UUID tenant, UUID outlet);
  Availability setAutoSend(UUID tenant, UUID user, UUID outlet, boolean on);
  /** Sends what is due. Called every 30 seconds by the background job. Returns how many were sent. */
  int dispatchDue();
  /** Meta's callback with delivery news. False when the signature is wrong (the caller answers 403). */
  boolean webhook(String rawBody, String signatureHeader);
  /** Meta's one-time check when the callback address is saved: returns the challenge to echo, or null when the code is wrong. */
  String verify(String mode, String token, String challenge);
}
