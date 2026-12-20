package app.galla.insights;

import app.galla.insights.InsightsDtos.*;
import java.util.UUID;

public interface AskService {
  Status status(UUID tenant, UUID outlet);
  /** A ready-made question, answered straight from the reports with no AI. */
  Answer quick(UUID tenant, UUID outlet, String id);
  /** A free-text question in any language. Needs AI to be set up. */
  Answer ask(UUID tenant, UUID user, UUID outlet, String question);
}
