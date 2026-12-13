# Automatic WhatsApp bills: Meta setup (H7)

The code is built and **off by default**. Nothing is sent until you do the steps below. Until then the cashier uses "Share on WhatsApp" (opens WhatsApp with the message ready), which keeps working.

## What you need (your side, not in the code)
1. A **Meta Business account** (business.facebook.com), verified with your business documents.
2. A **WhatsApp Business Platform** app (developers.facebook.com, My Apps, Create app, type Business, add the WhatsApp product).
3. A **phone number used only for WhatsApp Business** (not already on the normal WhatsApp app). Add and verify it in WhatsApp Manager. Note its **Phone number ID**.
4. A **permanent access token**: Business settings, Users, System users, add a system user, give it the app and the WhatsApp account, generate a token with `whatsapp_business_messaging` and `whatsapp_business_management`. Keep it secret.
5. The app's **App secret** (App settings, Basic).

## The message template (create in WhatsApp Manager, category Utility, language English)
Name it, for example, `bill_invoice`. Body with **six** variables, in this order:

```
Dear {{1}},

Thank you for your recent order at {{2}}!
Your invoice is now available. ✨

💰 Amount : {{3}}
📅 Date : {{4}}
🔗 View Invoice : {{5}}

How was your experience with your order at {{6}} today? Just reply to this message and tell us.
```
Values sent: 1 guest name (or "guest"), 2 outlet name, 3 amount with currency, 4 date and time in the outlet's time zone, 5 the bill link (`<site>/b/<code>`), 6 outlet name again.
Meta must approve the template (usually minutes to a day). If Meta asks for changes, the number and order of variables must still match the six above; tell me the final text if it has to change.

## Server settings (add to the server environment; I did not change any deploy file)
| Setting | Value |
|---|---|
| `GALLA_WHATSAPP_ENABLED` | `true` |
| `GALLA_WHATSAPP_PHONE_NUMBER_ID` | the Phone number ID |
| `GALLA_WHATSAPP_TOKEN` | the permanent token |
| `GALLA_WHATSAPP_TEMPLATE` | the template name, e.g. `bill_invoice` |
| `GALLA_WHATSAPP_TEMPLATE_LANG` | `en` (default) |
| `GALLA_WHATSAPP_APP_SECRET` | the App secret (needed to trust delivery news) |
| `GALLA_WHATSAPP_VERIFY_TOKEN` | any long random text you choose |
Restart the backend after adding them. Never put these in chat, in the repo or in the front end.

## Delivery status (optional but recommended)
In the app, WhatsApp, Configuration, Webhook: callback URL `https://<your site>/api/v1/public/whatsapp/webhook`, verify token = `GALLA_WHATSAPP_VERIFY_TOKEN`, subscribe to the `messages` field. Then bills show Sent, Delivered, Read or Could not be sent.

## Switching on
Setup, "Automatic WhatsApp bills": the switch appears once the server is connected. Turn it on per outlet. At billing the cashier ticks the guest's consent, then chooses **Send automatically**.

## Rules and costs
- Only guests who agreed (the consent tick) get a message; "Not to receive" is respected.
- Meta charges per conversation; check the current price list for India (utility conversations).
- If a send fails for a temporary reason it is retried up to 5 times; a refusal (bad number, template not approved) is final and shows the reason, and the cashier can send again.
