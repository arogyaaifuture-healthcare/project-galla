package app.galla.alerts;

import app.galla.alerts.AlertsDtos.*;
import java.util.List;
import java.util.UUID;

/** Owner alerts (void, discount, refund, cash difference) and the daily owner summary, by email and WhatsApp. Off until an owner switches it on. */
public interface OwnerAlertsService {
  SettingsView settings(UUID tenant, UUID outlet);
  SettingsView saveSettings(UUID tenant, UUID user, UUID outlet, SettingsIn in);
  RecipientsView recipients(UUID tenant);
  RecipientsView saveRecipients(UUID tenant, UUID user, RecipientsIn in);
  List<LogRow> log(UUID tenant);
  /** Sends a clearly marked test to the caller only. */
  TestOut test(UUID tenant, UUID user, UUID outlet);
  /** Looks for new events and tells the owners. Returns how many alerts were raised. Safe to run on several servers. */
  int runAlerts();
  /** Sends today's summary to each outlet whose chosen hour has come. Returns how many summaries were raised. */
  int runDigests();
  /** Sends the WhatsApp messages that are due. Returns how many went out. */
  int dispatchWhatsapp();
}
