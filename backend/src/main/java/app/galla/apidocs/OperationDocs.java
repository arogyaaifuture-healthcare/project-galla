package app.galla.apidocs;

import app.galla.subscription.AllowedWhenInactive;
import app.galla.subscription.RequiresActiveSubscription;
import io.swagger.v3.oas.models.Operation;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.regex.Pattern;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;

/**
 * Fills in what the code already knows so that no operation is undocumented: a readable group, a one-line summary from the method name,
 * the roles from @PreAuthorize, and the subscription rule. Text written by hand on an endpoint is kept and extended, never replaced.
 */
final class OperationDocs implements OperationCustomizer {
  private static final Pattern ROLE = Pattern.compile("'([A-Z_]+)'");
  private static final Map<String, String> GROUPS = Map.ofEntries(
      Map.entry("auth", "Sign in and account"), Map.entry("guestorder", "Table QR ordering"), Map.entry("ownsite", "Own ordering link"), Map.entry("alerts", "Owner alerts"),
      Map.entry("insights", "Ask Galla"), Map.entry("accounting", "Accounting"), Map.entry("books", "Accounting books"), Map.entry("reporting", "Reports"), Map.entry("ordering", "Orders"), Map.entry("catalog", "Menu"),
      Map.entry("delivery", "Delivery and riders"), Map.entry("integration", "Online platforms"), Map.entry("whatsapp", "WhatsApp"), Map.entry("subscription", "Subscription"),
      Map.entry("billing", "Bills and payments"), Map.entry("inventory", "Stock"), Map.entry("platform", "Platform admin"), Map.entry("outlet", "Outlets"), Map.entry("kitchen", "Kitchen"));

  @Override public Operation customize(Operation op, HandlerMethod method) {
    var type = method.getBeanType();
    op.setTags(new ArrayList<>(java.util.List.of(group(type))));
    if (op.getSummary() == null || op.getSummary().isBlank()) op.setSummary(sentence(method.getMethod().getName()));
    var lines = new ArrayList<String>();
    var roles = roles(method);
    if (!roles.isEmpty()) lines.add("**Roles:** " + String.join(", ", roles) + ".");
    else if (publicPath(method)) lines.add("**Public:** no sign-in needed.");
    else lines.add("**Roles:** any signed-in user of the restaurant.");
    if (AnnotatedElementUtils.hasAnnotation(method.getMethod(), RequiresActiveSubscription.class)) lines.add("**Subscription:** needs an active subscription (otherwise 403 SUBSCRIPTION_INACTIVE).");
    else if (AnnotatedElementUtils.hasAnnotation(method.getMethod(), AllowedWhenInactive.class)) lines.add("**Subscription:** works even when the subscription has ended.");
    var extra = String.join("\n\n", lines);
    op.setDescription(op.getDescription() == null || op.getDescription().isBlank() ? extra : op.getDescription() + "\n\n" + extra);
    if (publicPath(method) || isLogin(op)) op.setSecurity(java.util.List.of());      // an empty list switches the global lock off for this operation
    return op;
  }

  static String group(Class<?> type) {
    var parts = type.getPackageName().split("\\.");
    var last = parts.length == 0 ? "api" : parts[parts.length - 1];
    var known = GROUPS.get(last);
    return known != null ? known : Character.toUpperCase(last.charAt(0)) + last.substring(1);
  }

  /** "newCode" becomes "New code", "listPendingOrders" becomes "List pending orders". */
  static String sentence(String name) {
    var s = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2").toLowerCase();
    return Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  private static java.util.List<String> roles(HandlerMethod m) {
    var pre = AnnotatedElementUtils.findMergedAnnotation(m.getMethod(), PreAuthorize.class);
    if (pre == null) pre = AnnotatedElementUtils.findMergedAnnotation(m.getBeanType(), PreAuthorize.class);
    var out = new LinkedHashSet<String>();
    if (pre != null) { var mt = ROLE.matcher(pre.value()); while (mt.find()) out.add(mt.group(1)); }
    return new ArrayList<>(out);
  }
  private static boolean publicPath(HandlerMethod m) {
    var mapping = AnnotatedElementUtils.findMergedAnnotation(m.getBeanType(), org.springframework.web.bind.annotation.RequestMapping.class);
    var base = mapping == null || mapping.value().length == 0 ? "" : mapping.value()[0];
    var sub = AnnotatedElementUtils.findMergedAnnotation(m.getMethod(), org.springframework.web.bind.annotation.RequestMapping.class);
    var path = sub == null || sub.value().length == 0 ? "" : sub.value()[0];
    return (base + path).contains("/public/") || (base + path).endsWith("/public");
  }
  private static boolean isLogin(Operation op) { return op.getOperationId() != null && op.getOperationId().matches("(login|register|refresh|logout|passwordResetRequest|passwordResetConfirm).*"); }
}
