package app.galla.help;

import app.galla.security.CurrentUser;
import app.galla.subscription.AllowedWhenInactive;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Feedback and tickets for the signed-in restaurant user. They keep working after a subscription lapses, so a restaurant can always ask for help. */
@RestController @RequestMapping("/api/v1")
public class HelpController {
  public record FeedbackBody(@Min(1) @Max(5) int rating, @NotBlank @Pattern(regexp = "GENERAL|BILLING|MENU|PRINTING|DELIVERY|PERFORMANCE|TRIAL|OTHER") String category,
      @Size(max = 2000) String message, @Pattern(regexp = "MANUAL|TRIAL_ENDING|TRIAL_ENDED") String context, Boolean allowPublic) {}
  public record FeedbackStatus(boolean given, boolean ask) {}
  public record TicketBody(@NotBlank @Size(min = 3, max = 150) String subject, @NotBlank @Pattern(regexp = "GENERAL|BILLING|MENU|PRINTING|DELIVERY|SUBSCRIPTION|BUG|OTHER") String category,
      @NotBlank @Pattern(regexp = "LOW|NORMAL|HIGH|URGENT") String priority, @NotBlank @Size(max = 4000) String description, Map<String, String> context) {}
  public record ReplyBody(@NotBlank @Size(max = 4000) String body) {}

  private final HelpService help;
  public HelpController(HelpService help) { this.help = help; }

  @AllowedWhenInactive @PostMapping("/feedback") @ResponseStatus(HttpStatus.CREATED)
  void feedback(@Valid @RequestBody FeedbackBody b) { var c = CurrentUser.get(); help.sendFeedback(c.tenantId(), c.userId(), b.rating(), b.category(), b.message(), b.context(), Boolean.TRUE.equals(b.allowPublic()) && "OWNER".equals(c.role())); }
  @GetMapping("/feedback/status") FeedbackStatus feedbackStatus() { var t = CurrentUser.get().tenantId(); return new FeedbackStatus(help.hasGivenFeedback(t), help.shouldAskDaily(t)); }
  @GetMapping("/feedback/prompt") HelpService.Prompt prompt() { return help.prompt(CurrentUser.get().tenantId()); }

  @AllowedWhenInactive @PostMapping("/tickets") @ResponseStatus(HttpStatus.CREATED)
  HelpRepository.Ticket raise(@Valid @RequestBody TicketBody b) { var c = CurrentUser.get(); return help.raise(c.tenantId(), c.userId(), b.subject(), b.category(), b.priority(), b.description(), b.context()); }
  @GetMapping("/tickets") List<HelpRepository.Ticket> mine() { var c = CurrentUser.get(); return help.mine(c.tenantId(), c.userId(), c.role()); }
  @GetMapping("/tickets/{id}") HelpService.TicketDetail detail(@PathVariable UUID id) { var c = CurrentUser.get(); return help.detail(c.tenantId(), c.userId(), c.role(), id); }
  @AllowedWhenInactive @PostMapping("/tickets/{id}/messages") @ResponseStatus(HttpStatus.CREATED)
  void reply(@PathVariable UUID id, @Valid @RequestBody ReplyBody b) { var c = CurrentUser.get(); help.reply(c.tenantId(), c.userId(), c.role(), id, b.body()); }
  @AllowedWhenInactive @PostMapping("/tickets/{id}/close") void close(@PathVariable UUID id) { var c = CurrentUser.get(); help.close(c.tenantId(), c.userId(), c.role(), id); }
}
