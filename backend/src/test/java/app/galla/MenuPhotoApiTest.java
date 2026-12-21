package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** One picture per dish: who may set it, what is accepted, and that the public pages can read it. */
class MenuPhotoApiTest extends TenantApiBase {
  static byte[] jpeg(int n) { var b = new byte[n]; b[0] = (byte) 0xFF; b[1] = (byte) 0xD8; b[2] = (byte) 0xFF; return b; }
  static byte[] png(int n) { var b = new byte[n]; b[0] = (byte) 0x89; b[1] = 'P'; b[2] = 'N'; b[3] = 'G'; return b; }
  ResultActions putPhoto(Acct a, Object item, String type, byte[] data) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put("/api/v1/menu/items/" + item + "/photo").header("Authorization", "Bearer " + a.token()).contentType(type).content(data));
  }
  Object dish(Acct a) throws Exception {
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    return id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "150.00")).andExpect(status().isCreated()));
  }

  @Test void setListServeAndRemove() throws Exception {
    var a = register(); var item = dish(a);
    get(a, "/api/v1/menu/photos?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    putPhoto(a, item, "image/jpeg", jpeg(500)).andExpect(status().isOk());
    putPhoto(a, item, "image/png", png(600)).andExpect(status().isOk());
    get(a, "/api/v1/menu/photos?outletId=" + a.outlet()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].itemId").value(item.toString()));
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/menu-photos/" + item)).andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/png"));
    assertEquals(2, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='MENU_PHOTO_SET'", Integer.class, a.tenant()), "one audit row per change");
    mvc.perform(MockMvcRequestBuilders.delete("/api/v1/menu/items/" + item + "/photo").header("Authorization", "Bearer " + a.token())).andExpect(status().isOk());
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/menu-photos/" + item)).andExpect(status().isNotFound());
  }

  @Test void refusesWrongSizeTypeRoleAndOtherRestaurants() throws Exception {
    var a = register(); var item = dish(a);
    putPhoto(a, item, "image/jpeg", png(600)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PHOTO_TYPE"));
    putPhoto(a, item, "image/jpeg", jpeg(400_001)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PHOTO_TOO_BIG"));
    putPhoto(a, item, "image/jpeg", jpeg(50)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PHOTO_EMPTY"));
    putPhoto(a, item, "text/plain", jpeg(500)).andExpect(status().is4xxClientError());
    putPhoto(staff(a, "CASHIER"), item, "image/jpeg", jpeg(500)).andExpect(status().isForbidden());
    var other = register();
    putPhoto(other, item, "image/jpeg", jpeg(500)).andExpect(status().isNotFound());
    putPhoto(a, UUID.randomUUID(), "image/jpeg", jpeg(500)).andExpect(status().isNotFound());
  }
}
