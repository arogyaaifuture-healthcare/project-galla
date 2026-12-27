package app.galla.insights;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Chooses the AI provider from the server settings. Everything is off by default.
 * galla.ai.enabled, galla.ai.provider (anthropic or openai), galla.ai.api-key, galla.ai.model, galla.ai.api-base, galla.ai.timeout-seconds.
 *
 * Menu photos can use their own, free provider so that no restaurant sales data ever goes there: galla.ai.menu.api-key, .model, .provider (default openai), .api-base
 * (default Google Gemini's OpenAI-compatible address), .reasoning-effort and .max-answer-tokens. With no menu key, menu photos use the main AI above.
 */
@Configuration
class AiConfig {
  @Bean AiClient aiClient(ObjectMapper om, @Value("${galla.ai.enabled:false}") boolean enabled, @Value("${galla.ai.provider:anthropic}") String provider,
                          @Value("${galla.ai.api-key:}") String key, @Value("${galla.ai.model:}") String model, @Value("${galla.ai.api-base:}") String apiBase,
                          @Value("${galla.ai.timeout-seconds:30}") int timeoutSeconds) {
    if (!enabled) return new NoAiClient();
    var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(); var timeout = Duration.ofSeconds(Math.max(5, Math.min(120, timeoutSeconds)));
    if ("openai".equalsIgnoreCase(provider)) {
      if (model.isBlank() || (key.isBlank() && apiBase.isBlank())) return new NoAiClient();      // a self-hosted model needs no key but must say where it is
      return new OpenAiCompatAiClient(http, om, apiBase.isBlank() ? "https://api.openai.com/v1" : apiBase, key, model, timeout);
    }
    if (key.isBlank()) return new NoAiClient();
    return new AnthropicAiClient(http, om, apiBase.isBlank() ? "https://api.anthropic.com" : apiBase, key, model.isBlank() ? "claude-haiku-5-5" : model, timeout);
  }

  /** The AI used only for reading menu photos. Holds a NoAiClient unless galla.ai.menu.api-key and galla.ai.menu.model are both set. */
  record MenuAiOverride(AiClient client) {}

  @Bean MenuAiOverride menuAiOverride(ObjectMapper om, @Value("${galla.ai.menu.provider:openai}") String provider, @Value("${galla.ai.menu.api-key:}") String key,
                                      @Value("${galla.ai.menu.model:}") String model, @Value("${galla.ai.menu.api-base:}") String apiBase,
                                      @Value("${galla.ai.menu.reasoning-effort:}") String effort, @Value("${galla.ai.menu.max-answer-tokens:8192}") int maxTokens,
                                      @Value("${galla.ai.menu.timeout-seconds:40}") int timeoutSeconds) {
    if (key.isBlank() || model.isBlank()) return new MenuAiOverride(new NoAiClient());
    var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(); var timeout = Duration.ofSeconds(Math.max(5, Math.min(45, timeoutSeconds)));
    if ("anthropic".equalsIgnoreCase(provider)) return new MenuAiOverride(new AnthropicAiClient(http, om, apiBase.isBlank() ? "https://api.anthropic.com" : apiBase, key, model, timeout));
    return new MenuAiOverride(new OpenAiCompatAiClient(http, om, apiBase.isBlank() ? "https://generativelanguage.googleapis.com/v1beta/openai" : apiBase, key, model, timeout, effort, maxTokens));
  }
}
