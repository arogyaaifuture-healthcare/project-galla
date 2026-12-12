package app.galla.ordering;
import app.galla.ordering.OrderDtos.*;
import java.util.List;
import java.util.UUID;
/** Caller identity (tenant, user, role) always comes from the token; overrideToken is the X-Override-Token header or null. */
public interface OrderService {
  OrderDetail create(UUID tenant, UUID user, OrderIn in);
  List<OrderSummary> list(UUID tenant, UUID outlet, String statusOrNull);
  OrderDetail get(UUID tenant, UUID order);
  /** Creates a delivery order from an online platform, adds its lines at Galla's own prices and sends it to the kitchen, all in the caller's transaction. */
  OrderDetail createPartner(UUID tenant, UUID user, PartnerOrderIn in);
  OrderDetail addItem(UUID tenant, UUID user, UUID order, ItemIn in);
  OrderDetail addOpenItem(UUID tenant, UUID user, String role, UUID order, OpenItemIn in);
  SavedMenuItem saveAsMenuItem(UUID tenant, UUID user, UUID order, UUID item, UUID category);
  OrderDetail updateItem(UUID tenant, UUID user, UUID order, UUID item, ItemPatch patch);
  OrderDetail removeDraft(UUID tenant, UUID user, UUID order, UUID item);
  OrderDetail sendToKitchen(UUID tenant, UUID user, UUID order);
  OrderDetail cancelItem(UUID tenant, UUID user, String role, UUID order, UUID item, String reason, String overrideToken);
  OrderDetail cancelOrder(UUID tenant, UUID user, String role, UUID order, String reason, String overrideToken);
  OrderDetail transfer(UUID tenant, UUID user, UUID order, UUID table);
  OrderDetail merge(UUID tenant, UUID user, UUID target, UUID source);
}
