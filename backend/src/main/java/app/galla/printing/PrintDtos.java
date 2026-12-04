package app.galla.printing;
import jakarta.validation.constraints.*;
import java.util.UUID;

public final class PrintDtos {
  private PrintDtos() {}
  public record PrinterIn(@NotNull UUID outletId, @NotBlank @Size(max = 60) String name, @NotNull @Pattern(regexp = "BILL|KOT") String purpose,
      @NotNull @Pattern(regexp = "58|80", message = "Paper width must be 58 or 80 mm") String paperWidthMm, @NotNull @Pattern(regexp = "BROWSER|AGENT") String connection,
      UUID agentId, @Size(max = 200) @Pattern(regexp = "^$|^(tcp://[A-Za-z0-9.\\-]+:[0-9]{2,5}|usb:.{1,100})$", message = "Address looks like tcp://192.168.1.50:9100") String deviceAddress,
      UUID stationId, @Pattern(regexp = "CP437|CP850|CP858|CP1252") String codePage, Boolean opensCashDrawer) {}
  public record PrinterPatch(@Size(min = 1, max = 60) String name, @Pattern(regexp = "58|80", message = "Paper width must be 58 or 80 mm") String paperWidthMm, UUID agentId,
      @Size(max = 200) @Pattern(regexp = "^$|^(tcp://[A-Za-z0-9.\\-]+:[0-9]{2,5}|usb:.{1,100})$", message = "Address looks like tcp://192.168.1.50:9100") String deviceAddress,
      @Pattern(regexp = "CP437|CP850|CP858|CP1252") String codePage, Boolean opensCashDrawer, Boolean active) {}
  public record PrinterView(UUID id, UUID outletId, String name, String purpose, int paperWidthMm, String connection, UUID agentId, String deviceAddress, UUID stationId, String codePage,
      boolean opensCashDrawer, boolean active) {}
  public record PrintIn(UUID printerId, Boolean duplicate) {}
  /** mode HTML: the browser prints {@code html}. mode JOB: an agent will print job {@code jobId}. */
  public record PrintResult(String mode, UUID jobId, String html) {}
}
