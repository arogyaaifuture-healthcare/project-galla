package app.galla.alerts;

import app.galla.alerts.AlertsDtos.LogRow;
import app.galla.alerts.AlertsDtos.Settings;
import app.galla.alerts.AlertsDtos.SettingsIn;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for owner alerts and the daily digest. */
public interface AlertsRepository {
  record Person(UUID userId, String name, String role, String email, String phone, boolean emailOn, boolean whatsappOn, Instant consentAt, String whatsappPhone, boolean configured) {}
  record Event(UUID tenantId, UUID outletId, String kind, String key, String summary) {}
  record DigestOutlet(UUID tenantId, UUID outletId, String name, String timezone, int dayStartHour, int digestHour, String currencySymbol) {}
  record Due(UUID id, UUID tenantId, String phone, String kind, List<String> params, int attempts) {}
  record OutletFacts(String name, String currencySymbol) {}

  boolean outletExists(UUID tenant, UUID outlet);
  Optional<OutletFacts> outletFacts(UUID tenant, UUID outlet);
  Settings settings(UUID tenant, UUID outlet);
  void saveSettings(UUID tenant, UUID user, UUID outlet, SettingsIn in);
  String countryOf(UUID tenant);
  /** Active owners and managers, each with their saved alert choices (if any). */
  List<Person> people(UUID tenant);
  Optional<Person> person(UUID tenant, UUID user);
  /** Replaces everyone's choices at once: people not listed are removed. */
  void replaceRecipients(UUID tenant, List<RecipientRow> rows);
  record RecipientRow(UUID userId, boolean emailOn, boolean whatsappOn, Instant consentAt, String phone) {}
  /** True when this key is new (the alert should go out); false when it was already logged. */
  boolean logIfNew(UUID tenant, UUID outlet, String kind, String key, String summary);
  int logCount(UUID tenant, String kind, Instant since);
  List<LogRow> recentLog(UUID tenant, int limit);
  /** Things worth telling the owner about that happened after {@code since}, in outlets that have alerts on. */
  List<Event> newEvents(Instant since);
  List<DigestOutlet> digestOutlets();
  BigDecimal cashDifference(UUID tenant, UUID outlet, LocalDate date);
  /** False when this exact message was already queued. */
  boolean queueWhatsapp(UUID tenant, UUID user, String kind, String phone, List<String> params, String dedupeKey);
  List<Due> claimDue(int limit, Instant now);
  void markSent(UUID id, String providerId, Instant now);
  void markRetry(UUID id, String error, Instant next);
  void markFailed(UUID id, String error);
}
