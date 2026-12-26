package app.galla;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** The home page's Pricing pop-up reads the real plans: active ones with a price set, and nothing else. */
@SpringBootTest @AutoConfigureMockMvc
class PublicPlansApiTest extends IntegrationBase {
  @Autowired MockMvc mvc; @Autowired JdbcTemplate jdbc;

  void plan(String code, String name, boolean active, int monthly, int quarterly, int yearly) {
    jdbc.update("INSERT INTO plans(code,name,currency_code,price_monthly,price_quarterly,price_yearly,trial_days,max_outlets,max_users,active,sort_order) VALUES (?,?,'INR',?,?,?,30,2,15,?,900)", code, name, monthly, quarterly, yearly, active);
  }

  @Test void showsActivePlansWithAPriceAndNoSignIn() throws Exception {
    String tag = Long.toString(System.nanoTime() % 1000000);
    plan("PP_SHOW" + tag, "Shown " + tag, true, 1500, 4000, 14000);
    plan("PP_OFF" + tag, "Hidden off " + tag, false, 1500, 4000, 14000);
    plan("PP_ZERO" + tag, "Hidden zero " + tag, true, 0, 0, 0);
    try {
    mvc.perform(get("/api/v1/public/plans")).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", containsString("max-age=300")))
        .andExpect(jsonPath("$[?(@.name=='Shown " + tag + "')].priceMonthly").value(hasItem("1500.00")))
        .andExpect(jsonPath("$[?(@.name=='Shown " + tag + "')].priceQuarterly").value(hasItem("4000.00")))
        .andExpect(jsonPath("$[?(@.name=='Shown " + tag + "')].priceYearly").value(hasItem("14000.00")))
        .andExpect(jsonPath("$[?(@.name=='Shown " + tag + "')].trialDays").value(hasItem(30)))
        .andExpect(jsonPath("$[?(@.name=='Shown " + tag + "')].maxOutlets").value(hasItem(2)))
        .andExpect(jsonPath("$[?(@.name=='Hidden off " + tag + "')]").isEmpty())
        .andExpect(jsonPath("$[?(@.name=='Hidden zero " + tag + "')]").isEmpty());
    } finally { jdbc.update("DELETE FROM plans WHERE code LIKE ?", "PP\\_%" + tag); }
  }
}
