package app.galla.whatsapp;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Meta WhatsApp Cloud API settings, all from the server's environment (GALLA_WHATSAPP_*). Nothing is sent unless {@code enabled} is true and the credentials are filled in. */
@Component
class WhatsappSettings {
  private final boolean enabled; private final String phoneNumberId, token, template, lang, apiBase, appSecret, verifyToken, digestTemplate, alertTemplate;
  WhatsappSettings(@Value("${galla.whatsapp.enabled:false}") boolean enabled, @Value("${galla.whatsapp.phone-number-id:}") String phoneNumberId, @Value("${galla.whatsapp.token:}") String token,
      @Value("${galla.whatsapp.template:}") String template, @Value("${galla.whatsapp.template-lang:en}") String lang, @Value("${galla.whatsapp.api-base:https://graph.facebook.com/v21.0}") String apiBase,
      @Value("${galla.whatsapp.app-secret:}") String appSecret, @Value("${galla.whatsapp.verify-token:}") String verifyToken,
      @Value("${galla.whatsapp.digest-template:}") String digestTemplate, @Value("${galla.whatsapp.alert-template:}") String alertTemplate) {
    this.enabled = enabled; this.phoneNumberId = phoneNumberId.trim(); this.token = token.trim(); this.template = template.trim(); this.lang = lang.trim(); this.apiBase = apiBase.trim(); this.appSecret = appSecret.trim(); this.verifyToken = verifyToken.trim(); this.digestTemplate = digestTemplate.trim(); this.alertTemplate = alertTemplate.trim();
  }
  boolean ready() { return enabled && !phoneNumberId.isEmpty() && !token.isEmpty() && !template.isEmpty(); }
  /** Connected to Meta, whatever templates are set. */
  boolean connected() { return enabled && !phoneNumberId.isEmpty() && !token.isEmpty(); }
  String digestTemplate() { return digestTemplate; }
  String alertTemplate() { return alertTemplate; }
  String phoneNumberId() { return phoneNumberId; }
  String token() { return token; }
  String template() { return template; }
  String lang() { return lang; }
  String apiBase() { return apiBase.endsWith("/") ? apiBase.substring(0, apiBase.length() - 1) : apiBase; }
  String appSecret() { return appSecret; }
  String verifyToken() { return verifyToken; }
}
