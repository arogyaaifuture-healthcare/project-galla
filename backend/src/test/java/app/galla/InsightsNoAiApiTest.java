package app.galla;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** Ask Galla before any AI is set up: the default for every restaurant. */
class InsightsNoAiApiTest extends TenantApiBase {
  @Test void quickQuestionsWorkAndTypingAQuestionSaysWhyNot() throws Exception {
    var a = register();
    get(a, "/api/v1/insights/status?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.aiReady").value(false)).andExpect(jsonPath("$.quick.length()").value(9)).andExpect(jsonPath("$.askedToday").value(0));
    get(a, "/api/v1/insights/quick/today?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.ai").value(false)).andExpect(jsonPath("$.steps[0].rows[0].what").value("Date"));
    post(a, "/api/v1/insights/ask", Map.of("outletId", a.outlet(), "question", "sale?")).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_NOT_SET_UP"));
  }
}
