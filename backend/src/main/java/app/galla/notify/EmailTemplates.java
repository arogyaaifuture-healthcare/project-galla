package app.galla.notify;
import java.util.Map;

/** Plain-text email bodies. Values are cleaned of line breaks first so a restaurant name can never inject mail headers. */
public final class EmailTemplates {
  private EmailTemplates() {}
  public record Rendered(String subject, String body, String html) {}
  /** A "Label: value" line, or nothing when the value is empty, so optional details never leave a blank label behind. */
  private static String line(String label, String value) { return value == null || value.isBlank() ? "" : label + ": " + value + "\n"; }
  private static final java.time.format.DateTimeFormatter WHEN = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", java.util.Locale.ENGLISH);
  /** The time shown in emails, in Indian Standard Time (Galla serves restaurants in India). */
  public static String when(java.time.Instant at) { return WHEN.format(at.atZone(java.time.ZoneId.of("Asia/Kolkata"))) + " IST"; }

  private static String v(Map<String, String> vars, String k) { String x = vars.getOrDefault(k, ""); return x.replaceAll("[\\r\\n\\u2028\\u2029]+", " ").trim(); }

  /** Every email in two forms: plain text (also what the logging sender prints) and the branded HTML. */
  public static Rendered render(String code, Map<String, String> vars) {
    var t = renderText(code, vars);
    return new Rendered(t.subject(), t.body(), EmailLayout.fromText(t.subject(), t.body(), v(vars, "url")));
  }

  /** The sign-in code email for the platform (super admin). */
  public static Rendered signInCode(String name, String code, int minutes) {
    String who = name == null ? "" : name.replaceAll("[\\r\\n\\u2028\\u2029]+", " ").trim();
    String note = "It works once and expires in " + minutes + " minutes.";
    String text = "Hello " + who + ",\n\nYour Galla sign-in code is " + code + "\n" + note + "\n\nIf you did not ask for it, ignore this email: nobody can sign in without the code.\n\n— Galla";
    return new Rendered("Your Galla sign-in code", text, EmailLayout.code("Your Galla sign-in code", "Hello " + who + ",", code, "Enter it on the Galla sign-in page. " + note));
  }

  private record Text(String subject, String body) {}

  private static Text renderText(String code, Map<String, String> vars) {
    String name = v(vars, "restaurant"), url = v(vars, "url");
    String hi = "Hello " + name + ",\n\n";
    String foot = "\n\nOpen Galla: " + url + "\n\n— Galla";
    return switch (code) {
      case "TRIAL_ENDING" -> new Text("Your Galla free trial ends in " + v(vars, "days") + (v(vars, "days").equals("1") ? " day" : " days"),
          hi + "Your free trial ends on " + v(vars, "date") + ". To keep using Galla without a break, choose a plan and pay by UPI before then. Your data stays safe either way." + foot);
      case "TRIAL_ENDED" -> new Text("Your Galla free trial has ended",
          hi + "Your free trial ended on " + v(vars, "date") + ". Pay by UPI from the Subscription page to continue. Nothing has been deleted." + foot);
      case "RENEWAL_DUE" -> new Text("Your Galla plan renews on " + v(vars, "date"),
          hi + "Your current plan runs until " + v(vars, "date") + ". Renew from the Subscription page to avoid an interruption." + foot);
      case "PLAN_ENDED" -> new Text("Your Galla plan has ended",
          hi + "Your plan ended on " + v(vars, "date") + ". Renew from the Subscription page to continue. Nothing has been deleted." + foot);
      case "PAYMENT_CONFIRMED" -> new Text("Payment received — thank you",
          hi + "We have confirmed your payment of ₹" + v(vars, "amount") + " for invoice " + v(vars, "invoice") + ". Your plan now runs until " + v(vars, "date") + "." + foot);
      case "PAYMENT_REJECTED" -> new Text("We could not confirm your payment",
          hi + "We could not match the payment reference " + v(vars, "utr") + " to a payment received. Reason: " + v(vars, "reason") + ".\nPlease check the reference number and submit it again." + foot);
      case "TENANT_WELCOME" -> new Text("Welcome to Galla — your sign-in details",
          hi + "Your Galla account is ready.\n\nSign in with: " + v(vars, "email") + "\nTemporary password: " + v(vars, "password") + "\n\nYou will be asked to choose your own password the first time you sign in." + foot);
      case "REGISTRATION_RECEIVED" -> new Text("We received your Galla request",
          hi + "Thank you for registering with Galla. Your request has been sent and is waiting for approval from the Galla team. We will email you as soon as it is approved or if we need anything more; you do not need to do anything else.\n\n"
              + "What you sent us:\n" + line("Restaurant", name) + line("Owner", v(vars, "owner")) + line("Sign-in email", v(vars, "email")) + line("Sent on", v(vars, "submittedAt")) + foot);
      case "REGISTRATION_ADMIN_ALERT" -> new Text("New restaurant waiting for approval: " + name,
          "A new restaurant has asked for a Galla account and is waiting for your decision.\n\n"
              + line("Restaurant", name) + line("Owner", v(vars, "owner")) + line("Email", v(vars, "email")) + line("Submitted on", v(vars, "submittedAt")) + line("Restaurant ID", v(vars, "tenantId"))
              + "\nOpen the platform console, go to Restaurants, and approve or reject it: " + url + "\n\n— Galla");
      case "REGISTRATION_APPROVED" -> new Text("Your Galla account is approved",
          hi + "Good news: your request for " + name + " has been approved and you can sign in now with the email and password you registered with.\n\n"
              + (v(vars, "note").isEmpty() ? "" : "Message from the Galla team: " + v(vars, "note") + "\n\n")
              + (v(vars, "trialDays").equals("0") ? "To start using Galla, open the Subscription page, choose monthly, quarterly or yearly, and pay by UPI. You can start as soon as the payment is confirmed."
                  : "You have a free trial of " + v(vars, "trialDays") + " days, starting today. No payment is needed until it ends.")
              + (v(vars, "decidedAt").isEmpty() ? "" : "\n\nApproved on " + v(vars, "decidedAt") + ".") + foot);
      case "REGISTRATION_REJECTED" -> new Text("Your Galla request was not approved",
          hi + "We could not approve your request for " + name + ".\n\nReason: " + v(vars, "reason") + "\n"
              + (v(vars, "decidedAt").isEmpty() ? "" : "Decided on " + v(vars, "decidedAt") + "\n")
              + "\nIf you think this is a mistake, or you can fix what is missing, reply to this email or contact Galla support and we will look at it again." + foot);
      default -> throw new IllegalArgumentException("Unknown email template " + code);
    };
  }
}
