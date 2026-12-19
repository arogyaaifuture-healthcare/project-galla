package app.galla.whatsapp;

import java.util.List;

/** What other features may use of the WhatsApp connection: whether it is connected, which approved templates exist, and sending one template message. */
public interface WhatsappGateway {
  /** The server has Meta credentials and WhatsApp is switched on. */
  boolean connected();
  /** Approved template for the owner's daily summary; empty when not set. */
  String digestTemplate();
  /** Approved template for owner alerts; empty when not set. */
  String alertTemplate();
  WhatsappSender.Result send(String toE164, String template, List<String> params);
}
