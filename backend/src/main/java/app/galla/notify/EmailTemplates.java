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


  public static Rendered passwordResetCode(String name, String code, int minutes) {
    String who = name == null ? "" : name.replaceAll("[\\r\\n\\u2028\\u2029]+", " ").trim();
    String note = "It works once and expires in " + minutes + " minutes.";
    String foot = "If you did not ask to reset your password, ignore this email: your password stays as it is.";
    String text = "Hello " + who + ",\n\nYour Galla password reset code is " + code + "\n" + note + "\n\n" + foot + "\n\n— Galla";
    return new Rendered("Your Galla password reset code", text, EmailLayout.code("Your Galla password reset code", "Hello " + who + ",", code, "Enter it on the Galla page, together with the new password you want. " + note, "Your reset code", foot));
  }

  /** Lists travel in the payload as one string: rows are separated by control character 1, columns by control character 2. */
  private static final String ROW = String.valueOf((char) 1), COL = String.valueOf((char) 2);
  public static String rows(java.util.List<String[]> rows) {
    var sb = new StringBuilder();
    for (var r : rows) { if (sb.length() > 0) sb.append(ROW); sb.append(String.join(COL, java.util.Arrays.stream(r).map(c -> c == null ? "" : c.replaceAll("[\\x01\\x02\\r\\n]+", " ")).toList())); }
    return sb.toString();
  }
  private static java.util.List<String[]> table(Map<String, String> vars, String key) {
    String raw = vars.getOrDefault(key, "");
    if (raw.isBlank()) return java.util.List.of();
    return java.util.Arrays.stream(raw.split(ROW)).map(r -> r.split(COL, -1)).toList();
  }
  private static String lowStock(Map<String, String> vars, String hi, String foot) {
    var sb = new StringBuilder(hi);
    sb.append(v(vars, "count")).append(" item(s) at ").append(v(vars, "outlet")).append(" are at or below their reorder level:\n\n");
    for (var r : table(vars, "items")) sb.append("• ").append(r[0]).append(" — ").append(r.length > 1 ? r[1] : "").append(" left (reorder at ").append(r.length > 2 ? r[2] : "").append(")\n");
    sb.append("\nOpen Stock → Low stock to see them, and Stock → Buying to order more.").append(foot);
    return sb.toString();
  }
  private static String ownerDigest(Map<String, String> vars, String hi, String foot) {
    var sb = new StringBuilder(hi);
    sb.append("Here is how ").append(v(vars, "outlet")).append(" did on ").append(v(vars, "date")).append(".\n\n");
    sb.append("Sales: ").append(v(vars, "sales")).append(" from ").append(v(vars, "bills")).append(" bills (").append(v(vars, "paid")).append(" paid, ").append(v(vars, "unpaid")).append(" unpaid)\n");
    sb.append("Collected: ").append(v(vars, "collected")).append("   Still to collect: ").append(v(vars, "outstanding")).append('\n');
    sb.append("Discounts: ").append(v(vars, "discounts")).append("   Voids: ").append(v(vars, "voids")).append("   Refunds: ").append(v(vars, "creditNotes")).append('\n');
    sb.append("Cash difference at shift close: ").append(v(vars, "cashDifference")).append("\n");
    var methods = table(vars, "methods");
    if (!methods.isEmpty() && !(methods.size() == 1 && methods.get(0)[0].isEmpty())) { sb.append("\nPaid by:\n"); for (var r : methods) sb.append("• ").append(r[0]).append(" — ").append(r.length > 1 ? r[1] : "").append('\n'); }
    var top = table(vars, "topItems");
    if (!top.isEmpty() && !(top.size() == 1 && top.get(0)[0].isEmpty())) { sb.append("\nTop sellers:\n"); for (var r : top) sb.append("• ").append(r[0]).append(" — ").append(r.length > 1 ? r[1] : "").append(" sold, ").append(r.length > 2 ? r[2] : "").append('\n'); }
    sb.append("\nYou choose what you get under Insights → Owner alerts.").append(foot);
    return sb.toString();
  }
  private static String eod(Map<String, String> vars, String hi, String foot) {
    var sb = new StringBuilder(hi);
    boolean prov = v(vars, "provisional").equals("true");
    sb.append(prov ? "Provisional summary for " : "Day summary for ").append(v(vars, "outlet")).append(" — ").append(v(vars, "date")).append('\n');
    if (prov) sb.append("The day has not been closed yet, so these numbers can still change.\n");
    sb.append("\nSales: ₹").append(v(vars, "grandTotal")).append(" from ").append(v(vars, "bills")).append(" bills (").append(v(vars, "paid")).append(" paid, ").append(v(vars, "unpaid")).append(" unpaid)\n");
    sb.append("Collected: ₹").append(v(vars, "collected")).append("   Still to collect: ₹").append(v(vars, "outstanding")).append('\n');
    sb.append("Subtotal ₹").append(v(vars, "subtotal")).append(" · Discounts ₹").append(v(vars, "discounts")).append(" · Tax ₹").append(v(vars, "tax")).append('\n');
    sb.append("Voided bills: ").append(v(vars, "voided")).append(" (₹").append(v(vars, "voidedAmount")).append("). Cancelled orders: ").append(v(vars, "cancelled")).append('\n');
    if (!v(vars, "extras").isEmpty()) sb.append('\n').append(v(vars, "extras"));
    if (!v(vars, "stock").isEmpty()) sb.append('\n').append(v(vars, "stock"));
    var methods = table(vars, "methods");
    if (!methods.isEmpty()) { sb.append("\nBy payment method\n"); for (var m : methods) sb.append("  ").append(m[0]).append(": ₹").append(m.length > 1 ? m[1] : "").append('\n'); }
    var types = table(vars, "types");
    if (!types.isEmpty()) { sb.append("\nBy order type\n"); for (var m : types) sb.append("  ").append(m[0]).append(": ₹").append(m.length > 2 ? m[2] : "").append(" (").append(m.length > 1 ? m[1] : "").append(" bills)\n"); }
    var upi = table(vars, "upiBy");
    if (!upi.isEmpty()) { sb.append("\nUPI confirmed by hand (match these with your UPI statement)\n"); for (var m : upi) sb.append("  ").append(m[0]).append(": ").append(m.length > 1 ? m[1] : "").append(" payments, ₹").append(m.length > 2 ? m[2] : "").append('\n'); }
    var items = table(vars, "items");
    if (!items.isEmpty()) { sb.append("\nTop items\n"); for (var m : items) sb.append("  ").append(m[0]).append(" × ").append(m.length > 1 ? m[1] : "").append(" — ₹").append(m.length > 2 ? m[2] : "").append('\n'); }
    if (!v(vars, "counted").isEmpty()) {
      sb.append("\nCash drawer\n  Opening ₹").append(v(vars, "opening")).append("\n  Expected ₹").append(v(vars, "expected")).append("\n  Counted ₹").append(v(vars, "counted")).append("\n  Difference ₹").append(v(vars, "variance")).append('\n');
    }
    var warnings = table(vars, "warnings");
    if (!warnings.isEmpty()) { sb.append("\nPlease look at\n"); for (var m : warnings) sb.append("  • ").append(m[0]).append('\n'); }
    return sb.append(foot).toString();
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
      case "EOD_SUMMARY" -> new Text((v(vars, "provisional").equals("true") ? "Provisional day summary — " : "Day summary — ") + v(vars, "outlet") + " — " + v(vars, "date"), eod(vars, hi, foot));
      case "LOW_STOCK" -> new Text("Stock running low — " + v(vars, "outlet") + " — " + v(vars, "date"), lowStock(vars, hi, foot));
      case "OWNER_ALERT" -> new Text(v(vars, "kind") + " — " + v(vars, "outlet"),
          hi + v(vars, "summary") + "\n\n" + line("Restaurant", v(vars, "outlet")) + "\nOpen Galla and go to Orders → Reports or Activity to look closer. You choose which alerts you get under Insights → Owner alerts." + foot);
      case "OWNER_DIGEST" -> new Text("Today at " + v(vars, "outlet") + " — " + v(vars, "date"), ownerDigest(vars, hi, foot));
      case "PAYMENT_ACCOUNT_CHANGED" -> new Text("A UPI account on your Galla changed",
          hi + v(vars, "change") + ".\n\n" + line("Account", v(vars, "label")) + line("UPI ID", v(vars, "upiId")) + line("Payee name", v(vars, "payee")) + line("When", v(vars, "decidedAt"))
              + "\nGuests pay this UPI ID, so make sure the change was made by you or someone you trust. If it was not, open Settings → Payment accounts and fix it now, and change your password." + foot);
      case "PAYMENT_CLAIM_ADMIN_ALERT" -> new Text("Payment waiting to be confirmed: " + name,
          "A restaurant says it has paid by UPI. Check your bank or UPI statement for the reference number, then confirm or reject it.\n\n"
              + line("Restaurant", name) + line("Invoice", v(vars, "invoice")) + line("Amount", v(vars, "amount").isEmpty() ? "" : "₹" + v(vars, "amount")) + line("UPI reference (UTR)", v(vars, "utr")) + line("Sent on", v(vars, "submittedAt"))
              + "\nOpen the platform console, go to Payments: " + url + "\n\n— Galla");
      case "TICKET_ADMIN_ALERT" -> new Text((v(vars, "event").equals("reply") ? "New reply on ticket " : "New support ticket ") + v(vars, "number") + " — " + name,
          "A restaurant needs help.\n\n" + line("Restaurant", name) + line("Ticket", v(vars, "number")) + line("Subject", v(vars, "subject")) + line("Priority", v(vars, "priority")) + line("Category", v(vars, "category"))
              + "\nOpen the platform console, go to Tickets: " + url + "\n\n— Galla");
      case "TICKET_REPLIED" -> new Text("Galla support replied: " + v(vars, "subject"),
          hi + "The Galla support team has replied to your ticket " + v(vars, "number") + " (" + v(vars, "subject") + ").\n\nOpen Galla, go to Help, and read the reply there. Please do not reply to this email; answer inside the ticket so nothing gets lost." + foot);
      case "RESTAURANT_SUSPENDED" -> new Text("Your Galla account has been paused",
          hi + "The Galla team has paused your account, so billing is switched off for now. Your data is safe and nothing has been deleted.\n\n" + line("Reason", v(vars, "reason")) + line("Paused on", v(vars, "decidedAt"))
              + "\nIf you think this is a mistake, or want it switched on again, call +91 92582 26632 or write to support@galla.org.in." + foot);
      case "RESTAURANT_REACTIVATED" -> new Text("Your Galla account is active again",
          hi + "The Galla team has switched your account back on. You can sign in and bill as usual.\n\n" + line("Note", v(vars, "reason")) + line("Switched on", v(vars, "decidedAt")) + foot);
      default -> throw new IllegalArgumentException("Unknown email template " + code);
    };
  }
}
