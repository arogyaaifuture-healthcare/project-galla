package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.*;
import java.util.List;
import java.util.UUID;

/** Moving stock from one outlet to another: draft, send (stock leaves the sender), receive (stock arrives), or cancel. */
public interface TransferService {
  List<XferRow> list(UUID tenant, UUID outlet);
  XferView get(UUID tenant, UUID id);
  XferView create(UUID tenant, UUID user, XferIn in);
  XferView send(UUID tenant, UUID user, UUID id);
  XferView receive(UUID tenant, UUID user, UUID id, XferReceiveIn in);
  XferView cancel(UUID tenant, UUID user, UUID id);
}
