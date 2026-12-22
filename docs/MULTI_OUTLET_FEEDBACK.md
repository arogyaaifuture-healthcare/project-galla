# Multi-outlet, customer feedback, own-link auto-accept

## Multi-outlet
- **Add outlet:** the owner opens the restaurant name in the top bar → "+ Add outlet" (name, optional city). `POST /api/v1/outlets` (OWNER only). Country, timezone, currency, tax basics and state are copied from the first outlet; GSTIN, FSSAI and address are not (each outlet has its own).
- **Plan limit:** `PLAN_LIMIT_OUTLETS` (409) when the plan's outlet count is used up. The default plan allows **1 outlet**, so the platform admin must raise it for the restaurant first.
- **Switch:** the top-bar name becomes a list when there is more than one outlet. The choice is kept in this browser (`galla.outlet`); the page reloads so every screen uses it. How: every screen reads the first outlet of `/outlets`, and the API layer puts the chosen outlet first (`lib/outlet.ts`).
- **Not done:** a new outlet starts with an empty menu (use Central menu to copy); staff are not limited to certain outlets (all staff of the restaurant can switch); reports are per outlet, not combined.

## Customer feedback
- The customer's bill page (the WhatsApp/share link) shows "How was your visit?": 1–5 stars and an optional note. One answer per bill.
- 4–5 stars: if the owner saved a Google review link, a "Share it on Google" button appears. 1–3 stars: nothing is sent to Google; the comment stays with the restaurant.
- Owner/manager: Insights → Customer feedback (average, stars, recent comments). Owner saves the review link there. Only https Google addresses are accepted (g.page, google.com, goo.gl…).
- Honest limits: there is no push or WhatsApp alert for a bad rating yet (the owner sees it on that page); rating is asked only through the bill link, not through the own-order page.

## Own-link auto-accept
- Online orders → Your own link → "Accept orders automatically" (off by default). The order is accepted and sent to the kitchen at once, under the owner's login in the audit log.
- If anything fails (an item switched off, etc.) the order stays waiting as before, and the "order waiting" owner alert still applies.

## Rider message
- "Where is the rider?" now says when the rider has no login linked (the usual reason nothing shows).

## Database
- V040: `customer_feedback`, `outlets.google_review_url`, `ordering_pages.auto_accept`. Table count 151.
