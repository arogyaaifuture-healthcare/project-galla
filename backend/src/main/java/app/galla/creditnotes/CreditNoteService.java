package app.galla.creditnotes;

import app.galla.creditnotes.CreditNoteDtos.*;
import java.util.List;
import java.util.UUID;

public interface CreditNoteService {
  CreditNoteView create(UUID tenant, UUID user, String role, UUID billId, CreditNoteIn in, String overrideToken);
  Refundable refundable(UUID tenant, UUID billId);
  List<CreditNoteView> forBill(UUID tenant, UUID billId);
  CreditNoteView get(UUID tenant, UUID id);
}
