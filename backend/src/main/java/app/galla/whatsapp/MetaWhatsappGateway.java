package app.galla.whatsapp;

import java.util.List;
import org.springframework.stereotype.Component;

@Component
class MetaWhatsappGateway implements WhatsappGateway {
  private final WhatsappSettings cfg; private final WhatsappSender sender;
  MetaWhatsappGateway(WhatsappSettings cfg, WhatsappSender sender) { this.cfg = cfg; this.sender = sender; }
  @Override public boolean connected() { return cfg.connected(); }
  @Override public String digestTemplate() { return cfg.digestTemplate(); }
  @Override public String alertTemplate() { return cfg.alertTemplate(); }
  @Override public WhatsappSender.Result send(String to, String template, List<String> params) { return sender.send(to, template, cfg.lang(), params); }
}
