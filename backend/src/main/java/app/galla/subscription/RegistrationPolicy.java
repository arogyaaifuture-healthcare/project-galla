package app.galla.subscription;
import app.galla.subscription.SubscriptionPorts.PlatformSettings;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Whether a new restaurant must wait for the super admin before it can sign in. The super admin's setting wins; until it is set, the configured default (on) applies. */
@Component
public class RegistrationPolicy {
  public static final String KEY = "registration_requires_approval";
  private final PlatformSettings settings; private final boolean defaultRequired;
  RegistrationPolicy(PlatformSettings settings, @Value("${galla.registration.requires-approval:true}") boolean defaultRequired) { this.settings = settings; this.defaultRequired = defaultRequired; }
  public boolean requiresApproval() { return Boolean.parseBoolean(settings.get(KEY, String.valueOf(defaultRequired))); }
}
