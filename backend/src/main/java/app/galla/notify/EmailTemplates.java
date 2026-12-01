package app.galla.notify;
import java.util.Map;

/** Plain-text email bodies. Values are cleaned of line breaks first so a restaurant name can never inject mail headers. */
public final class EmailTemplates {
  private EmailTemplates() {}
  public record Rendered(String subject, String body) {}
  private static String v(Map<String, String> vars, String k) { String x = vars.getOrDefault(k, ""); return x.replaceAll("[\\r\\n\\u2028\\u2029]+", " ").trim(); }

  public static Rendered render(String code, Map<String, String> vars) {
    String name = v(vars, "restaurant"), url = v(vars, "url");
    String hi = "Hello " + name + ",\n\n";
    String foot = "\n\nOpen Galla: " + url + "\n\n— Galla";
    return switch (code) {
      case "TRIAL_ENDING" -> new Rendered("Your Galla free trial ends in " + v(vars, "days") + (v(vars, "days").equals("1") ? " day" : " days"),
          hi + "Your free trial ends on " + v(vars, "date") + ". To keep using Galla without a break, choose a plan and pay by UPI before then. Your data stays safe either way." + foot);
      case "TRIAL_ENDED" -> new Rendered("Your Galla free trial has ended",
          hi + "Your free trial ended on " + v(vars, "date") + ". Pay by UPI from the Subscription page to continue. Nothing has been deleted." + foot);
      case "RENEWAL_DUE" -> new Rendered("Your Galla plan renews on " + v(vars, "date"),
          hi + "Your current plan runs until " + v(vars, "date") + ". Renew from the Subscription page to avoid an interruption." + foot);
      case "PLAN_ENDED" -> new Rendered("Your Galla plan has ended",
          hi + "Your plan ended on " + v(vars, "date") + ". Renew from the Subscription page to continue. Nothing has been deleted." + foot);
      case "PAYMENT_CONFIRMED" -> new Rendered("Payment received — thank you",
          hi + "We have confirmed your payment of ₹" + v(vars, "amount") + " for invoice " + v(vars, "invoice") + ". Your plan now runs until " + v(vars, "date") + "." + foot);
      case "PAYMENT_REJECTED" -> new Rendered("We could not confirm your payment",
          hi + "We could not match the payment reference " + v(vars, "utr") + " to a payment received. Reason: " + v(vars, "reason") + ".\nPlease check the reference number and submit it again." + foot);
      case "TENANT_WELCOME" -> new Rendered("Welcome to Galla — your sign-in details",
          hi + "Your Galla account is ready.\n\nSign in with: " + v(vars, "email") + "\nTemporary password: " + v(vars, "password") + "\n\nYou will be asked to choose your own password the first time you sign in." + foot);
      case "REGISTRATION_RECEIVED" -> new Rendered("We received your Galla request",
          hi + "Thank you for registering. Your request is waiting for approval. We will email you as soon as your account is ready; you do not need to do anything else." + foot);
      case "REGISTRATION_ADMIN_ALERT" -> new Rendered("New restaurant waiting for approval: " + name,
          "A new restaurant has asked for a Galla account.\n\nRestaurant: " + name + "\nOwner: " + v(vars, "owner") + "\nEmail: " + v(vars, "email") + "\n\nOpen the platform console, go to Restaurants and approve or reject it: " + url + "\n\n— Galla");
      case "REGISTRATION_APPROVED" -> new Rendered("Your Galla account is approved",
          hi + "Good news: your request has been approved and you can sign in now with the email and password you registered with.\n\n"
              + (v(vars, "trialDays").equals("0") ? "To start using Galla, open the Subscription page, choose monthly, quarterly or yearly, and pay by UPI. You can start as soon as the payment is confirmed."
                  : "You have a free trial of " + v(vars, "trialDays") + " days, starting today. No payment is needed until it ends.") + foot);
      case "REGISTRATION_REJECTED" -> new Rendered("Your Galla request was not approved",
          hi + "We could not approve your request.\nReason: " + v(vars, "reason") + "\nIf you think this is a mistake, reply to this email or contact support." + foot);
      default -> throw new IllegalArgumentException("Unknown email template " + code);
    };
  }
}
