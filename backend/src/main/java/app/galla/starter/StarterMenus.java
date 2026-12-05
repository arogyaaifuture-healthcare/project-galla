package app.galla.starter;
import app.galla.starter.StarterDtos.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** The ready-made menus shipped with the app (classpath {@code starter-menus/*.json}). Read once at start-up. */
@Component
public class StarterMenus {
  static final List<String> KEYS = List.of("dhaba", "pizza");
  private final List<Template> templates;

  public StarterMenus(ObjectMapper om) {
    var all = new ArrayList<Template>();
    for (var key : KEYS) {
      try (InputStream in = StarterMenus.class.getResourceAsStream("/starter-menus/" + key + ".json")) {
        if (in == null) throw new IllegalStateException("Missing starter menu " + key);
        all.add(parse(om.readTree(in)));
      } catch (IOException e) { throw new IllegalStateException("Cannot read starter menu " + key, e); }
    }
    this.templates = List.copyOf(all);
  }

  public List<Template> all() { return templates; }
  public Optional<Template> byKey(String key) { return templates.stream().filter(t -> t.key().equals(key)).findFirst(); }

  /** Each item is [name, foodType, prices, optional description]; prices are "80" or "Half:120|Full:220". */
  static Template parse(JsonNode root) {
    var cats = new ArrayList<TemplateCategory>();
    for (var c : root.get("categories")) {
      var items = new ArrayList<TemplateItem>();
      for (var it : c.get("items")) {
        var prices = it.get(2).asText(); var desc = it.size() > 3 ? it.get(3).asText() : null;
        if (prices.contains(":")) {
          var sizes = new ArrayList<Size>();
          for (var part : prices.split("\\|")) { var kv = part.split(":", 2); sizes.add(new Size(kv[0], new BigDecimal(kv[1]).setScale(2).toPlainString())); }
          items.add(new TemplateItem(it.get(0).asText(), it.get(1).asText(), desc, List.copyOf(sizes), null));
        } else items.add(new TemplateItem(it.get(0).asText(), it.get(1).asText(), desc, List.of(), new BigDecimal(prices).setScale(2).toPlainString()));
      }
      cats.add(new TemplateCategory(c.get("name").asText(), List.copyOf(items)));
    }
    return new Template(root.get("key").asText(), root.get("title").asText(), root.get("description").asText(), root.get("note").asText(), List.copyOf(cats));
  }
}
