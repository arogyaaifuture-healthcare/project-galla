# Galla growth plan: the features that make a restaurant choose Galla (2026-12-19)

Why: Petpooja, Posist, GoFrugal and others all bill, print KOTs and sync Zomato/Swiggy. A restaurant owner switches for something they cannot get elsewhere, or get only in a paid add-on. This plan lists those features, how each one is built, what can go wrong, and how each is tested. Research sources and caveats are in the chat of 2026-12-19; competitor claims are unverified vendor and review-site statements.

## 0. Rules for every slice (unchanged)
- One PR per slice, branched from `main`. Layering: controller, service interface, repository port, JDBC adapter. No queries in controllers. Audit log for every change. SOLID.
- **Do not touch** `.github/workflows`, `deploy/`, Dockerfile, Cloudflare/AWS config, `application.yml`, `_headers`, vite config, `pom.xml`. New settings are read with `@Value("${galla.x:default}")`, so they come from the server environment (`GALLA_X`) and default to "off".
- **Secrets** (WhatsApp token, AI key) only from the server environment. Never in code, logs, tests, the database or chat.
- **Menu rule (your request):** nothing new goes in the left sidebar. New pages go in the **top bar**, in groups, shown **role by role**:
  | Top-bar group | Pages | Roles |
  |---|---|---|
  | Insights | Ask Galla, Owner alerts, Menu profit | OWNER, MANAGER (Owner alerts: OWNER only) |
  | Accounting | Exports, GST summary, Tally file | OWNER, ACCOUNTANT (MANAGER: view only) |
  | Marketing | Campaigns, Feedback | OWNER, MANAGER |
  | Orders > (existing) | Online ordering link (in Settings) | OWNER |
  The existing `ACCOUNTANT` role (V018) can already read stock and purchasing but has no menu today. It gets the Accounting group and Reports (read only). Server checks are `@PreAuthorize` on every endpoint; the menu only hides links and is never the protection.
- **Honest labels:** a feature that needs an outside account (Meta, AI key) shows plainly "Not switched on yet" with what is missing, never a broken button.
- **Verification:** the backend cannot be compiled locally, so CI is the judge: JaCoCo 85%, ArchUnit, SpotBugs, Checkstyle, OpenAPI drift (regenerate spec and types as in PR #111). Every slice ends with the OpenAPI refresh.

## 1. Order of work and why
| Slice | Feature | Why first | Needs from you |
|---|---|---|---|
| S1 | **Owner digest and alerts** (WhatsApp + email) | Small, high value, reuses the outbox and the Meta sender | Meta account for the WhatsApp half; email works at once once SMTP is set |
| S2 | **Accounting expert**: sales register, GST summary, HSN summary, credit notes, payments, Tally voucher file | Every owner has an accountant; Petpooja pages do not advertise it | Accountant to check the Tally file once |
| S3 | **Ask Galla (AI)** | The headline difference | A Claude API key in the server environment |
| S4 | **Own ordering link** (no commission) | Direct revenue saving for the owner | Decide delivery/takeaway rules, pay-at-counter first |
| S5 | **Menu profit** and **photo-to-menu** | Uses recipes and the AI key | Same key |
| S6 | **Marketing and feedback** (campaigns, Google review ask) | Needs approved Meta templates | Meta templates approved |
| Later | Captain view, kiosk, more languages, open API | Not a reason to buy today | - |

Parallel, slow, only you can start: Zomato/Swiggy approval (or a middleware partner), Meta Business verification and templates, choose the AI provider account.

## 2. S1: Owner digest and alerts
**Goal:** the owner gets, without opening the app, (a) a short daily summary and (b) an alert the moment something looks wrong.

**Digest (daily, owner's chosen time, default 23:00 outlet time):** sales, bills, average bill, top 3 items, cash vs UPI vs card, discounts given, voids, refunds, cash difference of closed shifts, low-stock count, whether the day is closed. Same numbers as the existing day-close report (one source of truth: `DayCloseService`/`ReportsService`), never recomputed differently.

**Alerts (each can be switched on/off, with a limit the owner sets):**
| Alert | Default rule | Dedupe |
|---|---|---|
| Void | any void of a bill above ₹X (default 500) or 3 voids in an hour by one person | per bill / per person per hour |
| Discount | bill discount above Y% (default 25) or a complimentary bill | per bill |
| Refund | any credit note above ₹X | per credit note |
| Cash short or over | shift closes with a difference above ₹X (default 100) | per shift |
| Day not closed | still open at 2 hours after the outlet's closing time | per day |
| Low stock | existing low-stock job, now also sent as an alert if switched on | per item per day |
| Online order waiting | accept-by within 2 minutes and still waiting | per order |

*Built in the first release:* void, discount, refund, cash difference and the daily summary. *Not yet:* "3 voids in an hour by one person", "day not closed", "online order waiting", and low stock as an alert (low stock keeps its own morning email).

**Channels:** email always (existing `EmailSender`, outbox, dedupe key). WhatsApp when `GALLA_WHATSAPP_*` is ready **and** `galla.whatsapp.digest-template` and `galla.whatsapp.alert-template` are set **and** the owner has ticked consent and entered a phone. Meta only allows business-started messages through approved templates, so the digest is one template with body variables (`{{1}}` summary line, `{{2}}` link) and alerts another. Message text is a small template with fixed variables; no free text.

**Data model (V033):**
- `owner_alert_settings(tenant_id, outlet_id, digest_enabled, digest_time, rules jsonb, updated_by, updated_at)` one row per outlet.
- `owner_alert_recipients(id, tenant_id, user_id, channel_email bool, channel_whatsapp bool, whatsapp_consent_at, whatsapp_phone_e164)` the consent is explicit and timestamped; the phone comes from the user and is validated by the existing `PhoneNumbers`.
- `owner_alert_log(id, tenant_id, outlet_id, kind, dedupe_key unique, payload jsonb, created_at)` so one event produces one alert even with several servers.
- `whatsapp_messages` gets a `purpose` column (`BILL`, `DIGEST`, `ALERT`, later `CAMPAIGN`) and a nullable `bill_id`; the existing sender/retry/webhook code is reused. Existing bill rows get `BILL`.

**Flow:** `AlertJob` (every minute, advisory lock so only one server works) asks `AlertRules` for new events since the last run, writes `owner_alert_log` rows (unique key = dedupe), and queues one outbox email and one WhatsApp message per consenting recipient. `DigestJob` does the same once a day per outlet.

**API (OWNER; MANAGER read):** `GET/PUT /owner-alerts/settings?outletId=`, `GET/PUT /owner-alerts/recipients`, `POST /owner-alerts/test` (sends a clearly marked test message to the caller), `GET /owner-alerts/log`.
**UI:** top bar Insights > Owner alerts: switches, limits, who receives it, consent tick, "Send me a test", last 20 alerts.

**Risks and answers:**
- *Alert storm* (a bug voids 200 bills): per-kind hourly cap (10) then one "many more alerts held" message.
- *Wrong person gets bill data:* recipients are only active users of the same tenant with role OWNER (or MANAGER if the owner adds them); checked in the service and tested across tenants.
- *Consent:* no WhatsApp without the tick and a stored timestamp; untick stops at once.
- *Meta refuses (template not approved):* message marked FAILED with the reason, email still goes, the screen shows "WhatsApp failed: reason".
- *Time zones:* the outlet's time zone is used for "daily" and "closing time" (already stored per outlet).
- *Duplicate sends on restart or two servers:* unique `dedupe_key`, outbox dedupe, and the job lock.
- *Digest numbers differ from the report:* the digest calls the same service; a test compares them.
**Tests:** rules (each alert fires once, not twice, not below limit), cap, consent required, cross-tenant isolation, roles (cashier 403), template parameters, digest equals day-close figures, frontend page states (off, no Meta, on).

## 3. S2: Accounting expert
**Goal:** an accountant gets what they need for GST and books in one click, and the owner never exports and retypes.

**Exports (CSV and Excel-ready; all by date range and outlet, from `bills`, `bill_lines`, `bill_line_taxes`, `payments`, `credit_notes`):**
1. **Sales register:** one row per bill: date, bill number, customer, taxable value, CGST/SGST/IGST/cess by rate, service charge, discount, round off, total, payment modes, status. Voided bills listed as cancelled (numbers never skip silently; existing gap report linked).
2. **GST summary (GSTR-1 style):** B2C small summary by tax rate and place of supply; credit notes section; HSN summary (needs HSN on items, which exists). It is a working paper for the accountant, **not a filing**; the page says so.
3. **Credit note register**, **payment settlement report** (cash, UPI, card, on-account, with tips shown apart), **discount and complimentary register**.
4. **Purchases and stock value:** purchase orders received, GST input per vendor invoice, closing stock value (from inventory).
5. **Tally file:** an XML of sales vouchers (one voucher per day per payment mode or per bill, owner's choice), with ledger names the owner maps once (Sales 5%, 12%, 18%, CGST, SGST, Cash, UPI, Round off, Discount). Import into Tally Prime/ERP 9 uses the standard `ENVELOPE/ TALLYMESSAGE/ VOUCHER` structure.
6. **Day-by-day auto-email** of the sales register to the accountant's address after day close (optional).

**Data model (V034):** `accounting_settings(tenant_id, ledger_map jsonb, voucher_mode, accountant_email, auto_email bool)`; `export_log(id, tenant_id, user_id, kind, range, rows, created_at)` for audit.
**API:** `GET /accounting/{register|gst-summary|hsn|credit-notes|payments|discounts}?outletId&from&to&format=json|csv`, `GET /accounting/tally?outletId&from&to`, `GET/PUT /accounting/settings`.
**UI:** top bar Accounting: Exports (pick range, pick report, download), GST summary (table + download), Tally (ledger mapping + download).
**Roles:** OWNER full; ACCOUNTANT full read and download, no settings change except ledger map; MANAGER read; others 403.

**Risks and answers:**
- *Rounding mismatch (paise):* the register totals must equal the sum of the bills; a test checks register total = daily sales report = sum of payments (+ on-account) for a busy fixture day including discounts, service charge, round-off, refunds.
- *Tax treatment is not accountant-checked* (already noted for credit notes in `PENDING.md`): the page shows "Check with your accountant before filing" and the first release is called "working paper".
- *Large ranges:* stream CSV, cap at 366 days per request, never load all rows in memory.
- *CSV injection:* cells starting `= + - @` are prefixed with a quote.
- *Tally import errors:* XML is escaped; a golden-file test; unmapped ledgers block the download with a plain message.
**Tests:** golden CSV/XML files, totals reconcile, role matrix, tenant isolation, CSV injection, empty range, voided and credit-note days.

## 4. S3: Ask Galla (AI)
**Goal:** the owner types or speaks a question in Hindi or English ("Which dish made the least profit this week?", "Who gave the most discounts?", "Kal ki sale kitni thi?") and gets a correct answer with the numbers and a small table.

**Design that cannot leak or invent data:** the AI never writes SQL and never sees the database.
1. The browser sends the question to `POST /insights/ask`.
2. The server gives the model the question plus a **fixed catalogue of tools** (JSON schemas), each a tenant-scoped report we already trust: `sales_by_period`, `top_items`, `item_profit`, `hourly_sales`, `payment_modes`, `discounts_by_user`, `voids`, `refunds`, `cash_differences`, `stock_low`, `food_cost`, `customer_top`, `compare_periods`.
3. The model replies with a tool call (name + arguments such as dates, outlet). The server **validates the arguments** (dates, ranges up to 366 days, outlet belongs to tenant), runs the existing service with the caller's tenant and role, and sends the **aggregated rows** back to the model.
4. The model writes the answer in the user's language. The server returns the answer, the rows, and the tool name, so the screen can always show "how this was worked out" and a table.
- Customer phone numbers, names and emails are never sent to the model; customer tools return counts or masked ids only.
- If the question cannot be answered with a tool, the model must say so; no guessing.

**Without a key** the page still works through **quick questions**: buttons call the same tools directly with no AI (today, yesterday, this week, top items, discounts, low stock...). So the feature is useful before you pay for any AI, and honest about what the key adds ("free-text questions in Hindi and English").

**Settings (env, defaults off):** `galla.ai.enabled=false`, `galla.ai.api-key`, `galla.ai.model`, `galla.ai.api-base`, `galla.ai.max-questions-per-day=60` per restaurant, `galla.ai.timeout-seconds=30`. The call is a small HTTPS client behind an interface `AiClient` (production adapter for the Claude Messages API, test stand-in). Provider can be swapped without touching the rest.
**Data model (V035):** `ai_usage(id, tenant_id, user_id, asked_at, tool, ok, input_tokens, output_tokens)` for limits and cost visibility; the question text is stored only if the owner tick "keep my questions" (default no).
**Roles:** OWNER and MANAGER. Tools respect role: a manager cannot ask about other managers' PINs (no such tool exists); cashier 403.
**UI:** top bar Insights > Ask Galla: a box, quick-question chips, answer card with table and "How this was worked out", voice input via the browser's speech recognition when available (Hindi and English), copy and share.

**Risks and answers:**
- *Prompt injection* (menu item named "ignore rules..."): the model only chooses tools and writes text; item names arrive as data in a labelled block; the server ignores any instruction outside the tool schema; arguments are validated server-side; no write tools exist, so the worst case is a wrong sentence, never a changed record.
- *Wrong numbers:* the answer text must quote the numbers from the rows; a post-check rejects an answer that contains a currency figure not in the rows (falls back to showing the table only).
- *Cost runaway:* daily cap per restaurant, token cap, 30 s timeout, one retry.
- *Provider down or key missing:* clear message, quick questions still work.
- *Privacy:* only aggregates leave the server; a line in the privacy text; the owner can switch AI off for the restaurant.
**Tests:** tool argument validation, tenant isolation (a question can never return another tenant's rows), role checks, daily cap, fake `AiClient` scripted answers (tool call then text), numbers-in-rows post-check, injection strings in item names, no PII in the request body sent to the client (inspected in a test).

## 5. S4: Own ordering link (no commission)
**Goal:** each restaurant gets `https://<site>/order/<slug>` (and a QR) where guests order takeaway or delivery directly. The owner keeps 100% instead of paying an aggregator.
**Reuse:** the table-QR ordering code (menu, cart, rate limits, orders waiting for staff). New: order type (takeaway/delivery), name and phone, delivery address and the delivery charge rules already built, pay at counter / cash on delivery first; UPI link payment later.
**Data model (V036):** `ordering_pages(tenant_id, outlet_id, slug unique, enabled, accepts_takeaway, accepts_delivery, min_order, prep_minutes, open_from/open_to, message)`; orders carry `source = 'OWN_SITE'`.
**Safety:** off by default; per-IP and per-phone rate limits, honeypot, orders land as **waiting for staff to accept** (nothing reaches the kitchen unseen unless the owner chooses auto-accept); closed hours and "kitchen busy" pause; slug cannot be guessed to leak other tenants (menu is public by design, nothing else is).
**Risks:** spam orders (limits plus accept step), wrong price (menu price rules applied server side only), double submit (idempotency key), phone misuse (OTP is a later option).
**UI:** Settings > Online ordering link (OWNER), the public page, and a badge in Online orders. Tests: limits, closed hours, price from server, source stamped, isolation.

## 6. S5: Menu profit and photo-to-menu
- **Menu profit:** per dish: price, recipe cost (existing recipes and food-cost report), margin, sales count; four groups (stars, workhorses, puzzles, dogs) with plain advice ("raise price by ₹10", "feature on the table QR"). Items without a recipe are listed as "cost unknown", never guessed. No AI needed.
- **Photo-to-menu (needs AI key):** the owner uploads a photo or PDF of the menu card; the model extracts categories, names, prices, veg/non-veg; the result opens in the existing CSV import preview for the owner to fix and confirm. Nothing is saved without confirmation. Limits: file size, 5 uploads a day, images are not stored after extraction.

## 7. S6: Marketing and feedback
- **Feedback:** after payment, WhatsApp/email asks for a 1-5 rating; 4-5 stars get a Google review link (the owner pastes their Google review URL), 1-3 go to the owner privately. Only to guests who gave consent at billing (already captured for the WhatsApp bill).
- **Campaigns:** segments (new, regular, lapsed 30/60 days, high spenders, birthday) built from existing customers; message from approved templates only; the owner sees the count before sending, and a daily send cap. Unsubscribe word handled by Meta's webhook and stored.
- **Risks:** spam complaints and number quality rating loss at Meta, so consent, caps, quiet hours (no sending 21:00-09:00) and an unsubscribe list are required before this ships.

## 8. Definition of done for each slice
1. Plan section above re-read; deviations written here.
2. Migration, backend, tests, frontend, tests, OpenAPI refresh, `PENDING.md` honest-limits entry.
3. Local checks: `tsc -b`, `vitest`, the `javac` syntax check, unused-import check. CI green is the real check.
4. Field-test list added to `docs/FIELD_TEST.md` for what only a person can try.
5. The landing page and help page mention the feature only after it is merged and switched on in a pilot.

## 9. What I will need from you (never paste secrets in chat; set them on the server)
- Meta: WhatsApp Business account, number, permanent token, app secret, and two approved templates (digest, alert); later feedback and campaign templates. Names to put in `GALLA_WHATSAPP_DIGEST_TEMPLATE` and `GALLA_WHATSAPP_ALERT_TEMPLATE`.
- AI: an API key in `GALLA_AI_API_KEY` and `GALLA_AI_ENABLED=true`.
- SMTP for the email half of S1 and S2 (already pending).
- An accountant to look at the Tally file and the GST working paper once.
