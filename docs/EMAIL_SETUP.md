# Email setup and what Galla emails

Galla sends all mail through one SMTP account. Nothing is configured in code: set these in the API server's env file (for example `/opt/galla/prod/api.env`) and restart the API.

| Setting | Example | What it does |
|---|---|---|
| `SPRING_MAIL_HOST` | your provider's SMTP host | Turns real sending on. Without it mail is only logged, never sent. |
| `SPRING_MAIL_PORT` | `587` | SMTP port. |
| `SPRING_MAIL_USERNAME` / `SPRING_MAIL_PASSWORD` | from your provider | Login. Keep the password only in the env file. |
| `GALLA_MAIL_FROM` | `Galla <non-reply@galla.org.in>` | The From address of every mail (use the exact mailbox you created). |
| `GALLA_MAIL_REPLY_TO` | `support@galla.org.in` (default) | Where a person's reply goes, so a reply to a no-reply mail still reaches support. |

Your provider must allow sending as `galla.org.in`: add the SPF and DKIM records it gives you (and a DMARC record) in the domain's DNS, or mail lands in spam.

## Who gets what

| Mail | To | When |
|---|---|---|
| Sign-in code, password reset code | the person | they ask (sent at once, not queued) |
| Welcome with temporary password | owner | platform admin onboards a restaurant |
| Request received / approved / rejected | owner | registration steps |
| New restaurant waiting for approval | super admins | a restaurant registers |
| Payment waiting to be confirmed | super admins | a restaurant submits a UPI reference |
| Payment received / not confirmed | owner | admin confirms or rejects |
| Trial ending / ended, renewal due, plan ended | owner | reminder job |
| Account paused / active again | owner | admin suspends or reactivates |
| New support ticket, new reply | super admins | a restaurant raises or answers a ticket |
| Support replied | owner | admin replies (not internal notes) |
| Day summary, low stock, alerts, digest | owner or chosen addresses | day close and alert schedules |
| UPI account changed | owner | a payment account is edited |

## Email log (audit)
Super Admin console, **Emails** tab: every queued mail with recipient, restaurant, status (waiting, sent, failed), the error for a failed one, and **Send again**. Each resend is written to the audit log (`EMAIL_RETRIED`). A mail is tried up to 5 times with growing gaps before it shows as failed.
