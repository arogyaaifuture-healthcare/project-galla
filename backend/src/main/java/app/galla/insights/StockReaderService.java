package app.galla.insights;
import app.galla.insights.StockReaderDtos.*;
import java.util.UUID;
public interface StockReaderService {
  boolean available();
  StockDraft read(UUID tenant, UUID user, StockReadIn in);
}
