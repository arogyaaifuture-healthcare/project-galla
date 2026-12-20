package app.galla.insights;

import java.time.Instant;
import java.util.UUID;

/** Port: the record of free-text questions, for the daily limit and for cost visibility. */
interface InsightsRepository {
  int askedSince(UUID tenant, Instant since);
  void recordUsage(UUID tenant, UUID user, Instant at, String tool, boolean ok, int inputTokens, int outputTokens);
}
