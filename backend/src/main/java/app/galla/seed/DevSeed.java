package app.galla.seed;

import app.galla.auth.AuthDtos.RegisterRequest;
import app.galla.auth.AuthService;
import app.galla.menu.MenuDtos.CategoryIn;
import app.galla.menu.MenuDtos.ItemIn;
import app.galla.menu.MenuService;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Demo data for local development only (profile "local"): one restaurant, an owner, a small menu.
 * Safe to run on every start: it does nothing when the demo owner already exists. Never active in production.
 */
@Component @Profile("local")
class DevSeed implements ApplicationRunner {
  static final String EMAIL = "owner@demo.galla.local";
  static final String PASSWORD = "demo-password-1";
  private static final Logger log = LoggerFactory.getLogger(DevSeed.class);
  private final AuthService auth; private final MenuService menu; private final JdbcClient db;
  DevSeed(AuthService auth, MenuService menu, JdbcClient db) { this.auth = auth; this.menu = menu; this.db = db; }

  record Dish(String name, String price, String type, String code) {}

  @Override public void run(ApplicationArguments args) {
    if (db.sql("select count(*) from users where lower(email)=:e").param("e", EMAIL).query(Integer.class).single() > 0) { log.info("Dev seed already present"); return; }
    var res = auth.registerApproved(new RegisterRequest("Demo Dhaba", "Demo Owner", EMAIL, PASSWORD), "local-seed");
    UUID tenant = res.body().user().tenantId(), user = res.body().user().id();
    UUID outlet = db.sql("select id from outlets where tenant_id=:t order by created_at limit 1").param("t", tenant).query(UUID.class).single();
    var menuData = java.util.Map.of(
        "Starters", List.of(new Dish("Paneer Tikka", "220.00", "VEG", "PT"), new Dish("Chicken 65", "260.00", "NON_VEG", "C65")),
        "Mains", List.of(new Dish("Dal Makhani", "240.00", "VEG", "DM"), new Dish("Butter Chicken", "320.00", "NON_VEG", "BC"), new Dish("Egg Curry", "190.00", "EGG", "EC")),
        "Breads & Rice", List.of(new Dish("Butter Naan", "60.00", "VEG", "BN"), new Dish("Jeera Rice", "140.00", "VEG", "JR")),
        "Drinks", List.of(new Dish("Masala Chai", "30.00", "VEG", "MC"), new Dish("Fresh Lime Soda", "70.00", "VEG", "FL")));
    int sort = 0;
    for (var e : new java.util.TreeMap<>(menuData).entrySet()) {
      var cat = menu.createCategory(tenant, user, new CategoryIn(outlet, e.getKey(), sort++));
      for (Dish d : e.getValue()) menu.createItem(tenant, user, new ItemIn(outlet, cat.id(), d.name(), d.price(), d.type(), d.code(), null));
    }
    log.info("Dev seed created: sign in as {} / {} (development only)", EMAIL, PASSWORD);
  }
}
