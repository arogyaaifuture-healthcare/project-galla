package app.galla.whatsapp;

import java.util.List;

/** Port for sending one approved template message. Production: Meta Cloud API. Tests: a stand-in. */
public interface WhatsappSender {
  /** @param retry true when trying again later may work (network trouble, rate limit, server error); false for a permanent refusal (bad number, template not approved). */
  record Result(boolean ok, boolean retry, String messageId, String error) {
    public static Result sent(String id) { return new Result(true, false, id, null); }
    public static Result retryLater(String error) { return new Result(false, true, null, error); }
    public static Result refused(String error) { return new Result(false, false, null, error); }
  }
  Result send(String toE164, String template, String lang, List<String> params);
}
