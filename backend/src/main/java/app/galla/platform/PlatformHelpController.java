package app.galla.platform;

import app.galla.help.HelpRepository;
import app.galla.help.PlatformHelpService;

import app.galla.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Platform inbox for tickets and the feedback overview. Support staff and the super admin both work here. */
@RestController @RequestMapping("/api/v1/platform")
public class PlatformHelpController {
  public record ReplyBody(@NotBlank @Size(max = 4000) String body, boolean internal, @Pattern(regexp = "OPEN|IN_PROGRESS|WAITING_CUSTOMER|RESOLVED|CLOSED") String status) {}
  public record StatusBody(@NotBlank @Pattern(regexp = "OPEN|IN_PROGRESS|WAITING_CUSTOMER|RESOLVED|CLOSED") String status) {}
  public record ApprovalBody(boolean approved) {}
  public record AssignBody(UUID assigneeId) {}

  private static final String STAFF = "hasAnyRole('SUPER_ADMIN','SUPPORT')";
  private final PlatformHelpService help;
  public PlatformHelpController(PlatformHelpService help) { this.help = help; }
  private static UUID me() { return CurrentUser.Platform.get().userId(); }

  @GetMapping("/tickets") @PreAuthorize(STAFF)
  List<HelpRepository.Ticket> inbox(@RequestParam(required = false) String status, @RequestParam(required = false) String priority, @RequestParam(required = false) UUID tenantId, @RequestParam(required = false) UUID assignee) { return help.inbox(status, priority, tenantId, assignee); }
  @GetMapping("/tickets/{id}") @PreAuthorize(STAFF) PlatformHelpService.Detail detail(@PathVariable UUID id) { return help.detail(id); }
  @PostMapping("/tickets/{id}/reply") @PreAuthorize(STAFF) void reply(@PathVariable UUID id, @Valid @RequestBody ReplyBody b) { help.reply(me(), id, b.body(), b.internal(), b.status()); }
  @PostMapping("/tickets/{id}/status") @PreAuthorize(STAFF) void status(@PathVariable UUID id, @Valid @RequestBody StatusBody b) { help.setStatus(me(), id, b.status()); }
  @PostMapping("/tickets/{id}/assign") @PreAuthorize(STAFF) void assign(@PathVariable UUID id, @RequestBody AssignBody b) { help.assign(me(), id, b.assigneeId()); }
  @PostMapping("/feedback/{id}/approval") @PreAuthorize(STAFF) void approval(@PathVariable UUID id, @RequestBody ApprovalBody b) { help.approveReview(me(), id, b.approved()); }
  @GetMapping("/feedback") @PreAuthorize(STAFF) PlatformHelpService.FeedbackOverview feedback(@RequestParam(required = false) UUID tenantId) { return help.feedback(tenantId); }
}
