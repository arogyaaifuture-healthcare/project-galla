package app.galla.purchasing;

import app.galla.purchasing.PurchasingDtos.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface PurchasingService {
  PoView createPo(UUID tenant, UUID user, PoIn in);
  PoView updatePo(UUID tenant, UUID user, UUID id, PoIn in);
  PoView po(UUID tenant, UUID id);
  List<PoSummary> pos(UUID tenant, UUID outlet, String status);
  PoView sendPo(UUID tenant, UUID user, UUID id);
  PoView cancelPo(UUID tenant, UUID user, UUID id, String reason);

  GrnView createGrn(UUID tenant, UUID user, GrnIn in);
  GrnView updateGrn(UUID tenant, UUID user, UUID id, GrnIn in);
  void deleteGrn(UUID tenant, UUID user, UUID id);
  GrnView grn(UUID tenant, UUID id);
  List<GrnSummary> grns(UUID tenant, UUID outlet, String status);
  GrnView postGrn(UUID tenant, UUID user, UUID id);
  GrnView voidGrn(UUID tenant, UUID user, UUID id, String reason);

  PaymentView pay(UUID tenant, UUID user, PaymentIn in);
  PaymentView voidPayment(UUID tenant, UUID user, UUID id);
  List<PaymentView> payments(UUID tenant, UUID vendor);
  Payables payables(UUID tenant, UUID outlet, UUID vendor);

  ReturnView returnToVendor(UUID tenant, UUID user, ReturnIn in);
  List<ReturnView> returns(UUID tenant, UUID outlet);
}
