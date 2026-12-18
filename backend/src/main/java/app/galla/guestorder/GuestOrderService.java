package app.galla.guestorder;

import app.galla.guestorder.GuestOrderDtos.*;
import java.util.List;
import java.util.UUID;

public interface GuestOrderService {
  PublicMenu menu(String token, String caller);
  GuestOrderView submit(String token, GuestIn in, String caller);
  GuestOrderView status(String token, UUID id, String caller);
  List<PendingView> pending(UUID tenant, UUID outlet);
  GuestOrderView accept(UUID tenant, UUID user, UUID id);
  void reject(UUID tenant, UUID user, UUID id, String reason);
  ModeView mode(UUID tenant, UUID outlet);
  ModeView setMode(UUID tenant, UUID user, UUID outlet, String mode);
  List<TableQr> tables(UUID tenant, UUID outlet);
  TableQr newCode(UUID tenant, UUID user, UUID table);
}
