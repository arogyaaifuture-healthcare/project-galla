package app.galla.delivery;

import app.galla.delivery.DeliveryDtos.*;
import java.util.List;
import java.util.UUID;

public interface DeliveryService {
  DeliverySettingsView settings(UUID tenant, UUID outlet);
  DeliverySettingsView saveSettings(UUID tenant, UUID user, UUID outlet, DeliverySettingsIn in);
  List<DeliverySlabView> slabs(UUID tenant, UUID outlet);
  List<DeliverySlabView> saveSlabs(UUID tenant, UUID user, UUID outlet, DeliverySlabsIn in);
  DeliveryQuoteOut quote(UUID tenant, DeliveryQuoteIn in);

  List<RiderView> riders(UUID tenant, UUID outlet);
  RiderView createRider(UUID tenant, UUID user, RiderIn in);
  RiderView updateRider(UUID tenant, UUID user, UUID id, RiderIn in);

  DeliveryView saveForOrder(UUID tenant, UUID user, UUID order, DeliveryIn in);
  DeliveryView forOrder(UUID tenant, UUID order);
  List<DeliveryView> list(UUID tenant, UUID outlet, boolean active);
  DeliveryView get(UUID tenant, UUID id);
  DeliveryView assign(UUID tenant, UUID user, UUID id, UUID rider);
  /** A staff member moves the delivery; the rider endpoint uses riderStatus. */
  DeliveryView status(UUID tenant, UUID user, UUID id, String to, String note);
  DeliveryView overrideCharge(UUID tenant, UUID user, UUID id, DeliveryOverrideIn in);

  List<RiderJobView> jobs(UUID tenant, UUID user);
  DeliveryView riderStatus(UUID tenant, UUID user, UUID id, String to, String note);
  /** The newest saved position of the rider on this delivery, for the staff board. */
  RiderPlace riderPlace(UUID tenant, UUID delivery);
  RiderLocationOut location(UUID tenant, UUID user, RiderLocationIn in);
  TrackView track(String token);
}
