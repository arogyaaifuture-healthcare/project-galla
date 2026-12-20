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
}
