package app.galla.integration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** Finds the adapter for a provider code. A provider without an adapter simply is not connected yet. */
@Component
public class AdapterRegistry {
  private final Map<String, PlatformAdapter> byCode = new HashMap<>();
  AdapterRegistry(ObjectProvider<PlatformAdapter> adapters) { adapters.stream().forEach(a -> byCode.put(a.provider(), a)); }
  public Optional<PlatformAdapter> find(String provider) { return Optional.ofNullable(byCode.get(provider)); }
}
