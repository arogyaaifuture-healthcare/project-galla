# Pending work and checks (kept up to date)

## Phase 0 / Phase 1 — done in code and tests
Every acceptance item in `TECHNICAL_PLAN.md` for Phase 0 and Phase 1 has a passing test in CI (backend, e2e, frontend, database, compose, python reference). SpotBugs + Checkstyle gates are on.

## Phase 0 / Phase 1 — needs a person (not testable in CI)
- Live smoke test on the deployed site: super admin emailed-code sign-in (proves SMTP), restaurant registers → super admin approves → approval email, plan selection, QR payment, super admin confirms → restaurant unlocked.
- Enter the platform UPI ID and payee name in the super admin console (Settings), then one small real UPI payment.
- Offline billing: walk through `docs/OFFLINE_GO_LIVE.md` once on a real counter with the internet unplugged (only automated tests so far); set up the print agent's local token if you want printing with no internet.
- Real receipt printer (browser print dialog today): model and paper width, check the layout.
- WhatsApp bill, Slice A (manual share link, consent, public page, QR) is built. Slice B (automatic send through Meta, templates, delivery status, server PDF) is not built and needs a Meta Business account.
- Slow tab switching on the live site: measure `/api/v1/...` time in the browser Network tab and note the AWS region (Mumbai `ap-south-1` is closest to India).
- Deployment docs carry a banner saying production is AWS EC2 + Cloudflare; the Oracle steps are history. `deploy/` files were not touched on purpose.

## Decisions taken
- Yearly plan price ₹4,999 is a placeholder; edit under Plans in the console.
- Landing page rebuilt to the supplied reference: feature, how-it-works, pricing, reviews and contact open in a 3D pop-up. Reviews, plans, demo video and per-feature videos are empty until real ones are added in `landingContent.ts`; no address or social links are shown. The offline card says it is switched on per counter until the field test (`OFFLINE_GO_LIVE.md`) is done; daily reports are available.
- Phase 2 is delivered in slices, one PR each, never touching workflow/deploy files.

## Phase 2 — done in code and tests
Printing (renderer, ESC/POS, print agent, KOT auto-print), restaurant UPI ID with dynamic QR, reports + CSV, day close + reopen, end-of-day email, kitchen board, legal/invoice fields (HSN, Indian grouping, en/hi), orders history, cashier collections report, E2E 8/11/22.
Not built on purpose: QR image upload (UPI ID with generated QR chosen instead); live push to screens (SSE) — screens poll.
Needs a person: real printer with the print agent, real UPI scan, SMTP/WhatsApp, live site.

## Phase 1B (everyday billing, plan 25.25 order) — one PR per slice
Done: kitchen item statuses/bump/recall (#37); billing switches, reason lists, OPEN_ITEM permission (#40); ready-made starter menus (#41, extra, requested).
In progress: price rules (5). Resolver + tests are in; still to do: rule CRUD endpoints, apply on line add (snapshot price_source/price_rule_id/list_unit_price), `/catalog/pos` carries rules, rules screen, chips on lines.
Done: shifts and cash movements (open/close with blind count, cash in/out/safe drops, payments stamped with the cashier's shift, SHIFT_REQUIRED, day close blocked while open, screen "Shifts & cash"). Field test list: `docs/FIELD_TEST.md`.
Done (H3): coupons (admin page "Coupons", all refusal reasons, per-total/day/guest limits, void gives the use back), complimentary bills (reason list, cashier needs manager PIN, outlet chooses whether the restaurant bears tax), tips (outside the bill, in the shift drawer when cash, in reports). Not verified by a lawyer or accountant: how NC bills and tips are treated for tax in your state.
Done: combos, packaging line, open items, kitchen expo view, barcode, customer display, central menu publish, EOD keys (including customer credit), screens S18–S26. Still open: browser E2E 34–44 (not written; the API tests cover the behaviour).
Billing leftovers (PR C) limits: the customer display shows items and subtotal only (no UPI QR, no tax lines) and works only in the same browser on the same computer; the Cloudflare site must serve the app for `/display` (untested, `_headers` untouched). Barcode scanning is a keyboard-wedge rule (35 ms, 4 characters) that is NOT verified with a real scanner; barcodes are not copied by central menu publish. Central menu copies categories, items, sizes and option groups; it does not copy price rules, combos, barcodes or short codes, and an item that already exists by name at the target is skipped, not linked. Taxes are tenant-wide so no tax mapping is needed. ADD_ONLY adds only new things. Outlet edits to a published item are tracked by a database trigger. Browser E2E 34–44 not written.
Acceptance: BX01–BX91 as Java tests, V013's DB cases, E2E 34–44.
Also asked for, not yet planned: breakfast/lunch/dinner menus shown by time of day; owner to confirm starter-menu prices.
Outside Phase 1B: 2R registers, 2O offline, 2W WhatsApp.

## Phase 6 — Zomato / Swiggy / online orders (see `ZOMATO_SWIGGY_INTEGRATION.md`)
Built and merged (#50, #51, #54-#63): integration accounts with encrypted write-only credentials; idempotent order inbox and status machine with accept-by expiry; item mapping with re-check of waiting orders; accept into a PARTNER delivery order priced from the Galla menu (manual and per-store auto-accept in a savepoint); platform cancel of an accepted order; public signed webhook (raw body, 256 KB, 401/404/422 rules); `PlatformAdapter` interface; fake `provx` platform (off unless `GALLA_INTEGRATION_FAKE_PLATFORM=true`); outbound job queue and worker (retries, backoff, row-lock claiming); staff status moves; settlements, payouts, reconciliation report and CSV; screens: Online orders (Inbox, Item mapping, Reconciliation, Platform stores).
Not built: real Zomato/Swiggy adapter (slice 7, blocked on platform approval, documentation and credentials); supervised pilot (slice 8); E2E 51-55 browser tests against the fake; rate limiting on the public webhook route; a nav badge showing waiting online orders; kitchen-screen display of the platform name on partner orders.
Needs a person: set `GALLA_INTEGRATION_KEY` in the AWS environment (generate with `openssl rand -base64 32`, never share it); apply to Zomato/Swiggy or a middleware partner and share the documentation (the Zomato developer pages could not be read from here); choose the pilot restaurant; test sound on the real kitchen tablet.
Until slice 7 passes the platform's own certification, Galla must not be described to restaurants as "integrated with Zomato/Swiggy". Manual entry of partner orders remains the fallback.

## Screen redesign
POS order screen restyled to the supplied design (soft green, rounded cards, category rail, order panel). Other screens keep the current look until asked.

### H4 credit notes and refunds: honest limits
- Backend is verified by CI only; nothing was tried on a real counter yet (see docs/FIELD_TEST.md B3).
- Refunds need the internet (not available offline).
- Card and UPI refunds are made by the cashier in the card/UPI app; Galla records the reference. It does not move the money.
- Credit notes print through the browser (Print). They are not yet sent to the thermal printer.
- The component tax of a refund uses the line's taxable value for each component. Tax and legal treatment of credit notes is not checked by an accountant.
- Restock is only recorded (hook for the inventory module).

### H5 packaging, open items and combos: honest limits
- Backend is verified by CI only; nothing was tried on a real counter yet (docs/FIELD_TEST.md B4).
- These need the internet. The offline till does not add packaging, open items or combos: a combo sold offline goes as one line at the combo price, with no kitchen split.
- A combo is billed whole. Its price is split over the parts by their menu prices (exact to the paisa), so tax follows each part. The bill and print show each part with its share, not one combo line with indented parts.
- The kitchen and KOT show the parts with the combo name; the combo header line itself is not sent to a station.
- A combo's quantity cannot be changed once added: remove it and add it again. A combo cannot contain a combo.
- Stock is not reduced yet (no inventory module): the combo parts are ready for it.
- Open items: the open line stays an open line after "Save to menu"; there is no "who added it" column.
- Packaging tax uses the outlet's packaging tax profile; whether that treatment is right for your invoices has not been checked by an accountant.

### H6 customer QR on the table: honest limits
- Off by default (mode Off). Backend is verified by CI only; nothing was tried on real phones yet (docs/FIELD_TEST.md B5).
- The guest menu shows menu prices. Price rules (happy hour, area prices) are applied when the order is made, so the bill can differ. The page says taxes and discounts are on the final bill.
- No online payment: the guest pays at the counter.
- In "straight to the kitchen" mode the order waits for staff when the table has items not yet sent or its bill is already made.
- A guest can only add orders; they cannot see the bill or change or cancel a sent order.
- Anyone who scans the QR can order. Limits are 12 orders per 10 minutes per phone address, 8 per table, and 3 waiting per table. These counters are kept in memory on one server, so a restart resets them.
- A manager can make a new code for a table at any time; the old printed QR stops working.
- Needs the internet on the guest's phone and the counter. The offline till does not take guest orders. Staff screen checks every 15 seconds (instant push comes with H8).

### H8 live kitchen screens: honest limits
- Backend is verified by CI only; not yet tried on a real kitchen tablet (docs/FIELD_TEST.md B6).
- This is "hold the request until the board changes", not a permanent socket. The server compares the board about once a second per outlet, so a change reaches the screen in about 1-2 seconds. It was chosen because it works through Cloudflare and the current server setup with no configuration change.
- A waiting screen holds one server request for up to 20 seconds at a time. Up to 60 screens can wait at once on a server; beyond that the screen quietly goes back to refreshing every 5 seconds.
- If the live link fails, the board refreshes every 5 seconds as before; nothing is lost.
- Only the kitchen board is live. The counter's "Guest orders waiting" and the online-orders inbox still check every 15 seconds or so.

### H7 automatic WhatsApp bills: honest limits
- **Never tried against Meta.** There are no Meta credentials yet, so the code is verified only with a stand-in sender in CI. First real send is docs/FIELD_TEST.md B7.
- Off by default at two levels: server settings (GALLA_WHATSAPP_*) and a per-outlet switch. Setup steps are in docs/WHATSAPP_META_SETUP.md; the server settings must be added to your server environment (no deploy file was changed).
- Meta must approve a template with six variables in a fixed order. If Meta asks for a different text or variable count, a small code change is needed.
- Sends go out within about 30 seconds (background job). Retries: up to 5 times with growing waits; a refusal is final.
- The date in the message uses the outlet's time zone; the amount is the bill total with the outlet's currency symbol.
- Delivery status needs the webhook and the app secret set up; without them the status stays at Sent.
- Meta's conversation charges apply and are not tracked in Galla.
- The bill link is kept only until the message is sent, then removed from the queue row.
- Only the bill is sent. Order-ready or other WhatsApp messages and customer replies (WhatsApp ordering) are not built.

### Inventory I1 (stock items and the ledger): honest limits
- Backend verified by CI only; not tried by a real stock-keeper yet (docs/FIELD_TEST.md B8).
- Stock moves by hand (opening, wastage, adjustments) and, from I2, automatically on paid bills for dishes that have recipes.
- Purchasing, counts, reports, transfers, production and CSV import now exist (I3, I4 and the inventory-leftovers PR).
- Opening stock can be entered once per item and outlet; later corrections are adjustments. Found stock enters at the current average cost.
- A wastage or removal worth more than the outlet limit (default 500) needs an owner or manager; there is no PIN prompt yet, the stock-keeper simply cannot save it.
- Quantities are counted in grams, millilitres or pieces. No density conversions (a litre of oil is not a kilogram).
- Stock levels are per outlet but items are shared by the whole restaurant. The screen uses the first outlet. Per-outlet reorder overrides exist in the database but not on the screen.
- Available to every plan (the plan feature flag is not wired). Kitchen and captain logins cannot record wastage.
- Item units cannot be changed after creation; switch an item off and make a new one instead.

### Inventory I2 (recipes and automatic deduction): honest limits
- Backend verified by CI only; not tried in a real kitchen yet (docs/FIELD_TEST.md B9).
- Only plain ingredients are used (no prep items such as gravy base, no production). That comes in I4.
- A size (variant) needs its own recipe or must reuse the dish recipe with a portion factor. There is no silent fallback to the dish recipe; otherwise it shows as "No recipe".
- Combos, open items and anything without a recipe are never deducted. They appear in "Sold without a recipe" and never block billing.
- Bills paid before the outlet's first recipe are not deducted. A recipe saved after a bill was made does not apply to that bill (the version in force at bill time is used).
- A refund puts stock back only for lines marked "put back in stock". A void puts back whatever remains of the deduction, at the original cost.
- If the stock step fails, the bill still goes through and the failure is written to Activity as INVENTORY_CONSUMPTION_FAILED. There is no automatic retry job; the button "Check for bills with no stock taken off" retries bills from the last 3 days.
- Stock can go below zero (the default policy allows it for sales). Cost uses the average at the moment of sale; if no price is known yet, the cost is recorded as unknown (0).
- Ingredients are counted in grams, millilitres or pieces; a recipe line cannot use pack units.

### Inventory I3 (buying): honest limits
- Backend verified by CI only; not tried in a real kitchen (docs/FIELD_TEST.md B10).
- No photo or PDF of the vendor invoice can be attached yet.
- Voiding a receipt takes the stock back off at the **current average cost**, not the original purchase price, so the average can shift slightly. It is refused if that stock was already used and the outlet does not allow stock below zero.
- Returns post straight away (no draft) and cannot be voided yet. Credits reduce what you owe a vendor but are not tied to a specific invoice.
- A payment that is not set against an invoice is recorded but does not reduce the amount owed.
- Sending an order only marks it as sent; it does not e-mail or WhatsApp the vendor yet.
- Vendors are shared across outlets, and payables show all outlets together.

### Inventory I4 (counts and reports): honest limits
- Backend verified by CI only; see docs/FIELD_TEST.md B11.
- **Built later (inventory-leftovers PR, backend verified by CI only):**
  - Transfers between outlets (Stock → Transfers). Draft, send, receive with the quantity that really arrived, cancel. Stock keeps the cost it had when it left; a send is refused if that cost is unknown. A cancelled in-transit transfer returns the stock to the sender.
  - Prep-item production (Stock → Prep and production). One recipe version per prep item, shared by all outlets; a batch takes the ingredients off at their average cost and adds the prepared item at the real total cost. Prep items cannot be ingredients of other prep items.
  - CSV import of stock items, opening stock and recipes (Stock → Import), with "Check only". Nothing is saved if any row has a problem; at most 1000 rows.
  - Food cost % per dish and size (Reports → Food cost), at today's average prices. Add-ons are not listed; a dish with an ingredient of unknown price is marked "Some missing".
  - Running-low e-mail (Stock → Running low): once a business day after 08:00 outlet time, only if something is low, to the chosen addresses or else the owners. It is ON by default for every outlet, because the setting already defaulted to on; outlets that have no reorder levels get nothing. A "Send now" button sends it at once.
  - A stock block (low items, wastage, stock used by sales at cost) in the end-of-day e-mail. If stock cannot be read the e-mail still goes without it.
- **Still not built:** "theoretical vs actual" variance and a price-change report. A transfer cannot be partly sent.
- A count is not frozen against sales made while counting. The review shows what moved since the count started; the best time to count is before opening or after closing. There is no "re-freeze".
- Counts cannot be approved by the person who submitted them. A restaurant with a single user needs a second login (manager) to approve.
- CSV import: the file must be comma separated with a header row; there is no Excel (.xlsx) import.

### Guests (PR A: customers, on account, loyalty, reservations, tokens): honest limits
- Backend verified by CI only; not tried at a real counter (docs/FIELD_TEST.md B12).
- On-account and points payments need the internet. They are hidden while offline; the offline sync still accepts only cash, card, UPI and other.
- Refunds (credit notes) still choose cash, card, UPI or other. For a bill that was put on account, the refund also lowers what the customer owes (up to what is still owed on that bill); the cashier must not also hand back cash for that part.
- Points are earned when a bill is fully paid, whatever the payment method. A bill put on account earns points straight away. Points paid for with points do not earn points (when counted on the bill total).
- Voiding a bill takes back its points, gives back points that were used, and clears what was still owed on it. Credit-note refunds take back points in proportion.
- Points that have passed their date cannot be spent; a nightly job (3:30 am India time) removes them. Taking back points can leave a balance below zero.
- A customer can be added to an order until it is paid. Bills already generated keep the guest name typed at billing; it is not linked to the customer automatically.
- Reservations: one table per reservation, staff entry only (no guest-facing booking, no SMS/WhatsApp reminder). The check against double booking uses the table and time only; it does not know which tables are free right now. Seating does not open an order for you.
- Token board: a token is the order number of a takeaway order. It shows PREPARING until every kitchen item is ready, then READY, and disappears once everything is served. It reads the latest business day and refreshes every 5 seconds. Orders without kitchen items do not appear.
- Customers are shared across outlets; reservations and ledger entries belong to one outlet.
- Not built: customer import from CSV, birthdays/anniversary offers, tiered loyalty, WhatsApp messages to customers, statements for credit customers, per-customer credit reports.

### Delivery and riders (PR B): what is built and honest limits
- Built: delivery charge rules (none, flat, distance bands; free above an amount; delivery radius; road factor; manager can set the charge with a reason) added to the bill as its own line, taxed with a chosen tax profile, never discounted; riders (own, with a login, or partner) and a Delivery board (placed, preparing, ready, assign a rider, picked up, delivered, could not deliver, cancel, take rider off); a rider page for a phone (their deliveries, call, open in Maps, status buttons, cash to collect, live location while the page is open); a customer tracking link `/track/<token>` (status, steps, first name of the rider, estimated minutes, last rider position as a Maps link; no customer name or phone; expires 2 hours after the delivery ends); rider location points deleted after 30 days.
- Not built: a live map picture (no map provider chosen; the page gives a link to the position instead); WhatsApp or SMS messages to the customer when the order is picked up, nearby or delivered (the "nearby" flag and the minutes estimate are worked out, but nothing is sent); automatic move from the kitchen to "ready" (staff press Ready on the board); partner-platform orders do not get our delivery charge; road routing (distance is straight line x road factor); a rider app that tracks with the screen off (the browser only shares location while the page is open on the screen; a phone app can be decided after the field test); cash collected by the rider is shown but not reconciled in the shift.
- The customer link opens `/track/...`; this needs the Cloudflare site to serve the app for that path just as it does for `/b/...` bill links. I could not check this from here (the hosting settings are not touched): open one tracking link after the deploy.
- Cancelling a delivery does not cancel the order or void its bill; do that in Billing.
- The charge is worked out when the bill is made. If the address changes after that, void the bill first.
- Test in the field: docs/FIELD_TEST.md B13.

## Master to-do (written 2026-12-16, everything discussed so far)
Plan agreed on 2026-12-15 to finish all pending items in about two days using a few large pull requests.
1. PR A Guests (customers, on account, loyalty, reservations, token display): MERGED (#102).
2. PR B Delivery and riders: built, see above.
3. PR C Billing leftovers: customer-facing display screen, barcode scanning for items, central menu publish to several outlets. WhatsApp ordering (behind an off switch; it needs the owner's Meta setup, see docs/WHATSAPP_META_SETUP.md).
4. PR D The owner's bug reports, to be fixed after the features and each checked on the live site first: (a) the app feels slow: measure the live site, find the slow screens; (b) after opening Settings the first two or three tabs/buttons do not work and their pages do not show: find which tabs and any console errors; (c) offline mode and installing the app (PWA) do not work: nothing can be done after login while offline and the install option is not visible; read the service worker and offline code and test on a real device; (d) other bugs the owner found: to be listed by the owner.
5. Housekeeping: compliance and deploy docs that still say Oracle (hosting is AWS EC2 for the backend and Cloudflare for the UI).
6. Stock leftovers (transfers, prep-item production, CSV import, low-stock email, food-cost %, end-of-day stock block): built in the inventory-leftovers PR (2026-12-18), backend verified by CI only.
7. Owner-side tasks: H1 field test on a real counter (docs/FIELD_TEST.md), Meta/WhatsApp, SMTP and UPI setup, rider login accounts.
8. Standing rules: no changes to workflows, deploy files, Docker, Cloudflare/AWS config, application.yml, build files or `_headers`; honest reporting; never paste secrets in chat; small number of large PRs to save tokens.

## Bug-list round (PR D, 2026-12-17) - what was done and what was not
Done (by reading and building the code; the live site could not be reached from the build environment, so nothing below was measured on production):
- Slowness: the app was one 957 kB script file. Pages now load on first use (main file 686 kB) and are fetched quietly a few seconds after sign-in so they still open offline. The subscription lookup no longer repeats on every click.
- Settings -> Setup: the five requests that fill the tabs were all-or-nothing, so one failing request left tabs empty. They now load independently and the page says which part failed.
- Install: there was no install button at all. Settings now has an "Install the app" card (Chrome/Edge button, iPhone steps, manual steps) and the manifest has an id.
Not done / needs your decision or details:
- Opening the app offline after a reload still shows the sign-in page, because sign-in needs the server. Offline billing is designed for a paired counter whose session stays open (see OFFLINE_GO_LIVE.md). Letting a reloaded device in without the server needs a security decision (quick PIN gate) - not built.
- "First 2-3 tabs not working after Settings": I could not reproduce it without a login on the live site. The Setup all-or-nothing load is the one cause found in code. Please tell me which exact tabs/buttons and what you see (blank, error text, nothing happens) if it persists.
- Other bugs you found: not yet received.

## Dashboard cards are rearrangeable (2026-12-17)
Every card on the order-screen dashboard (today at a glance, cash, tables, takeaway and delivery, top items, needs attention, channels, hourly) has a grip bar. Drag it with mouse or finger, or use the up/down arrows (or arrow keys on the grip); the order is remembered per role on that device only (not on the server, so it does not follow the person to another device). "Reset layout" restores the default. Cards wrap to the screen width and have no fixed width. Checked in a real browser at 1280 and 390 px wide with a test page; not yet checked on a real phone.

## UI fixes round 2 (2026-12-17)
Found by running the app in a real browser with a mocked server:
- **Footer/blank page bug:** the page frame's grid still had a row for a removed menu bar, so the footer took the big stretchy row (a huge white pill in the middle) and the page content was squeezed or invisible. The frame is now a simple column: header, menus, scrolling content, footer.
- **Setup tab clipped:** on desktop the Setup panels had a fixed height with hidden overflow, so Billing/Everyday billing/QR/WhatsApp cards were cut off. They now take the height they need and the page scrolls.
- **A broken page no longer blanks the app:** an error in one page is caught inside the page area (menus stay; "Try again"; changing page clears it) and is logged to the console.
- **Sidebar reduced** to Dashboard, Kitchen, Menu, Online orders, Orders, Reports, Settings, Help (plus My deliveries for riders); the chef picture is gone. Everything else is in the top menus (Orders, Menu, Settings). Missing icons added (guests, delivery, tokens, coupons, menu times, shifts, stock, central menu).
- **Dashboard drag:** dragging now swaps once the pointer passes the middle of the card it crosses (the earlier rule often did nothing), and the board scrolls when you drag near its top or bottom edge. Checked with a real mouse in a headless browser; not on a real phone.

## Backend hardening round 1 (2026-12-17)
Done: V032 hot-path indexes; optional per-request access cache (off by default, env `GALLA_ACCESS_CACHE_SECONDS`). Details and what was checked: `docs/PERFORMANCE.md`.
Open: load test with k6 (`tools/loadtest`) against a staging server; push updates instead of polling; server-side `/catalog/pos` cache; trigram search index; decide the cache delay.

## UI round 3 (2026-12-18)
Checked in a real browser at 1440/1920 px and 390 px with realistic mock data:
- **Phone unreadable:** the colour tokens followed the phone's dark mode, but the screens are light-only, so light text landed on the peach background. The app now always uses the light palette (the dark palette is kept for an explicit `data-theme="dark"`, which no screen sets).
- **Pop-up forms cut off (Add stock item etc.):** the page card's blur/animation made it the frame for pop-ups, so they were clipped to the card, sat under the header and were see-through. Fixed in `shell.css`; applies to every pop-up (12 `.modal` + the confirm/PIN dialogs).
- **Stock (and other pages built from stacked blocks):** extra height was spread between the rows, giving giant buttons and fields. Blocks now stack from the top.
- **Dashboard layout:** two columns on wide screens (full-width for the summary, tables, needs-attention and hourly cards), one on phones; cards in a row share a height. Tables show 8 at a time. "1 order needs a look" strip is compact.
- **Dashboard drag:** a tall card swapped straight back under the pointer (flicker, so nothing moved). Fixed; a card now swaps after the pointer is at most 90 px / 140 px into the one it crosses. Verified drag + reload keeps the order on desktop, narrow and phone-emulated sizes. Real finger drag on a phone is not tested.
- Settings tabs checked at 1440 and 1920 px: all five open with content.
Not covered: pages whose real server answers differ from the mock (a "Shifts & cash" screen shows the error card with the mock's empty answer; it recovers with "Try again").

## S1 owner alerts and daily summary (docs/GROWTH_PLAN.md)
- Built: Insights → Owner alerts (top bar). Void, big discount, refund and cash-difference alerts, plus a nightly summary, by email now and WhatsApp when connected. Everything is off until an owner switches it on.
- Needs from you for WhatsApp: the Meta setup in `docs/WHATSAPP_META_SETUP.md`, then two approved templates and their names in `GALLA_WHATSAPP_DIGEST_TEMPLATE` and `GALLA_WHATSAPP_ALERT_TEMPLATE`. Digest template takes 3 variables (restaurant and date, one-line summary, link); alert template takes 4 (restaurant, kind, summary, link). SMTP is needed for email.
- Not built yet: repeated-void-by-one-person, day-not-closed and online-order-waiting alerts.
- Field test: switch it on at a pilot counter, void a bill above the limit, close a shift with a cash difference, and check the phone and inbox.

## S2 · Accounting export (Accounting menu, top bar)

Built: sales register, GST summary (by rate, B2B, HSN, credit notes), payments by method, credit-note list; CSV downloads for each; one Tally XML file (a sales voucher per day, a credit-note voucher per day). Owner and Accountant download and rename the Tally ledgers; Manager can look only. The Accountant role now opens on Accounting and has no billing screens or menu editor. Every download and every change to the names is written to the activity log.

Honest limits:
- These are working papers from your bills, **not a GST return**. Your accountant should check them before filing.
- Tally: create the ledgers in Tally with the names shown on the page (or rename them on the page to match yours) before the first import, and have the accountant check the first file. Not tested against a live Tally here.
- Not built yet: purchases and stock-value export, automatic email of the pack to the accountant, a discount register, e-invoicing.
- Migration V034 adds one table (`accounting_settings`); the table count test is now 145.
- After merge: the OpenAPI file and `api-types.ts` need refreshing from the CI log (the drift test will say so).

## S3 · Ask Galla (Insights menu, top bar)

Built: nine quick questions that always work with no AI (today, yesterday, 7 days, this month, top items, payment methods, discounts, voids, busy hours), and free-text questions in English, Hindi or Hinglish once an AI provider is set up. Owner and Manager only. The assistant can only run eight fixed reports (no SQL, no writes); the server checks dates and the restaurant on every call. It sees totals only: no customer names, phones, emails, ids or tokens. A written answer that quotes a rupee figure not in the returned rows is replaced by "Here are the figures from your bills" and the exact table. Limit: 60 free-text questions per restaurant per 24 hours (`galla.ai.max-questions-per-day`). Question text is never stored; `ai_usage` keeps only time, tokens and success.

**To switch it on (server environment, never in chat or code):**
- Claude: `GALLA_AI_ENABLED=true`, `GALLA_AI_API_KEY=<key>` (optional `GALLA_AI_MODEL`, default `claude-haiku-5-5`).
- Free or self-hosted instead: `GALLA_AI_ENABLED=true`, `GALLA_AI_PROVIDER=openai`, `GALLA_AI_API_BASE=<address of an OpenAI-compatible server>`, `GALLA_AI_MODEL=<model name>`, and `GALLA_AI_API_KEY` if that service wants one (Groq, OpenRouter free models, or Ollama on your own machine need no card).
- Without these, nothing changes: the page shows the quick questions only.

Honest limits:
- Small free models are often weak at choosing tools and at Hindi; expect more "held back" answers. Test with real questions before relying on one. The Claude route is the one the wording was written for.
- Not built yet: food cost, stock, customers and item-profit tools (they need the S5 data); photo-to-menu; an owner switch to turn AI off per restaurant; per-question cost display.
- A discount reason or item name is free text typed by staff and is sent to the assistant (cut to 60 characters) inside the table rows, labelled as data.
- Tested against a local stand-in server only; the real providers need one live try after the key is set (see `docs/FIELD_TEST.md`).
- Migration V035 adds `ai_usage`; the table count test is now 146. OpenAPI refresh needed from the CI log after the first run.

## S4 · Your own ordering link (Online orders → "Your own link", top bar)
Each outlet can switch on a public page at `/order/<name>` where customers order pickup or delivery directly, with no aggregator commission.
- **How it works:** the owner turns it on, picks pickup and/or delivery, a minimum order, a prep time, optional opening hours, and can pause it. The link and a QR code are shown to share. Orders arrive as "waiting" on the Your own link tab and in the top-bar online-orders count. Staff (owner, manager, cashier) accept or turn down with a reason. Accepting creates a normal order, sends it to the kitchen and, for delivery, creates the delivery.
- **Honest limits:**
  - Every order waits for a person to accept. There is no auto-accept.
  - No online payment. The customer pays at pickup or on delivery.
  - No customer tracking link. The customer page shows status (waiting / accepted / turned down) while it is open.
  - The total shown is an estimate at menu prices; the final bill is made at the counter.
  - Opening hours use the outlet's own time zone and day start.
  - If the subscription has ended, the page shows "not found" and staff cannot accept.
- **Abuse protection:** per-IP and per-phone limits, a hidden spam field, retry-safe submissions, and a cap of 25 waiting orders (customers then see "busy").
- **Merge order:** V036 follows V035, so merge #115 (Ask Galla) first, then #116 (API docs), then this PR. No server settings are needed.

## API page and load test
- **API page:** `/api-docs/` on the app address (Swagger UI files in `frontend/public/api-docs/`, sign-in bar included). Every operation now has a group, a summary, its roles and its subscription rule, written from the code. Delete the folder to remove the page. It shows the API as of the last build (the live server keeps its own description off). See `docs/API.md`.
- **Load test:** `tools/loadtest/burst.mjs` (10,000 requests, no install) and its README. Verified here only against its built-in fake server; no real server has been measured.
- Decision for you: the API page is public on your app address (anyone can read which endpoints exist; they still need a token to call them). If you prefer it hidden, delete `frontend/public/api-docs/` and use it locally with `npx serve` instead.
- `sw.js` now leaves `/api-docs/` alone; before this, opening any non-app page would have replaced the saved offline app shell.

## Accounting books (Accounting page, top bar)
Tabs added: **Health check, Day book, Profit & loss, Cash & bank, Expenses, Money owed**, plus a GST position card under GST. Migration V037 adds the `expenses` table.
- **Expenses:** owner, manager and accountant add them (category, amount with the GST part, paid by cash/UPI/card/bank, bill number, note). They are never deleted; owner or accountant cancels one with a reason and it stays in the history.
- **Profit & loss:** income (sales without GST less refunds) minus stock bought (purchases less returns) minus expenses (without GST), compared with the same number of days just before.
- **Health check:** plain-language findings: loss, high stock buying, expense that jumped, discounts above 10%, cancelled bills, bills vs payments mismatch, days with sales not closed, overdue vendor bills, customer credit, GST to pay.
- **Downloads:** Expenses and Day book as CSV (formula-safe), in addition to the existing files.
- **Honest limits:**
  - Profit uses *stock bought*, not stock used, because stock is not valued at the start and end of the period. It is a working figure for the owner, not audited accounts.
  - Input GST counts only what is typed into purchase bills and expenses; what can be claimed is the accountant's call.
  - The Tally XML file still carries sales and credit notes only. Expense (payment) vouchers for Tally are not added yet; send the Expenses CSV for now.
  - There is no bank statement matching, no recurring expenses and no multi-outlet roll-up yet.
## Rider live location (Delivery)
- **Rider:** opens the Rider page on their phone and taps "Start sharing location" (keeps the screen awake while delivering). It shares only while that page is open; phones may stop sharing if the screen is locked.
- **Staff:** the Delivery board shows "Where is the rider?" for assigned and on-the-way orders: last seen time and a map (refreshes every 15 seconds while opened). Partner riders (Zomato/Swiggy) have no live location.
- **Customer:** the tracking link shows the rider on a map while the order is on the way. The map is OpenStreetMap's embed (no key needed).
- Honest limits: it is not a native app, so there is no background tracking; locations are kept only a short time (existing retention job).

## S5c. CA filing pack (Accounting → Downloads → CA filing pack)
- `GET /api/v1/books/ca-pack.zip?outletId&from&to` (OWNER, ACCOUNTANT; up to 366 days). A ZIP of 10 files: read-me, GSTR-1 working sheets by table (4A B2B, 7 B2C by rate, 9B credit notes, 12 HSN, 13 documents issued), a GSTR-3B working (3.1(a), credit notes, input tax typed in, net payable), sales register, expenses and day book. Built with the JDK zip writer, no new library. Download is recorded in the activity log (`CA_PACK_EXPORT`).
- What I checked on the web (not on the GST portal itself): table numbers 4A, 7, 9B, 12 and 13; the B2C-large limit of ₹1 lakh; HSN table split into B2B and B2C tabs since May 2025; 4 digits for turnover up to ₹5 crore and 6 above. I could not read the portal's current offline-tool column headers, so the column order is NOT verified and the pack says so. It is working papers, not an upload file.
- Not done: the portal's JSON/offline Excel format; splitting credit notes into registered and unregistered (CDNR/CDNUR); tax-head split of input credit; per-rate detail inside B2B invoices; expense and payment vouchers in the Tally XML.
- To make it filing-grade, a CA should look at one real month and tell us which layout they enter from (offline tool, JSON, Tally, Busy or their own software). Then we match that exactly.
## S5b. Spoken alerts (top bar "Voice on/off")
- Uses the browser's own text-to-speech (`speechSynthesis`, English-India voice). Per device, remembered in localStorage, off by default. It speaks when the waiting online-order count (platform orders plus your own link) or the ready-for-pickup count goes UP; it uses the counts the app already polls (every 20 s), so there is no new server call.
- Honest limit: it only speaks while Galla is open and the screen is awake. A phone that is locked or has the app closed will stay silent. Real background alerts need Web Push (service worker push handler, VAPID keys held on the server, a server-side sender and the owner allowing notifications). That is not built and needs server secrets from the user.
- Not spoken yet: owner alerts (low sales, voids), delivery events, and "read me today's sale". Ask Galla already takes spoken questions (microphone button).
## S5a. Menu profit (Stock → Reports → Menu profit)
- `GET /api/v1/inventory/reports/menu-profit?outletId&days=30` (OWNER, MANAGER, INVENTORY, ACCOUNTANT; days limited to 1-365). No migration.
- Per dish (and variant): paid portions and sales for the period, recipe cost from the food-cost report, margin per portion, profit. Dishes are grouped as star, workhorse, puzzle or dog; popular means at least 70% of an even share of portions, profitable means margin at least the portion-weighted average. Workhorses get a suggested price rise (₹5 steps, at most 10% of the price).
- Dishes with no recipe or incomplete stock costs are listed as "Cost unknown", never guessed. With fewer than 4 dishes that have both a cost and sales, no grouping is done and the screen says what to add.
- Honest limits: add-on prices are in the selling price but not the recipe cost, so margin reads slightly high; "stock bought" is not used (cost is the recipe cost at today's average stock cost, not the cost on the day of sale); combos and open items are left out; no rent, salary or tax.

## S4b. Own link: order progress for the guest, and an owner alert when nobody answers
- The guest's page now follows the order after acceptance: Accepted → Preparing → Ready → (On the way for delivery) → Done. The stage is worked out from the kitchen tickets and the delivery record, nothing new is stored (`OwnStage`). The page polls every 7 s and remembers the order in the browser (localStorage), so reopening the link shows it again until it is done or turned down.
- Owner alert `OWN_WAIT` (migration V038 widens the alert-log kind check; no new table): an own-link order still waiting 5 minutes after it was sent is alerted once, to the owners and managers chosen in Owner alerts, if alerts are on for the outlet. Same hourly cap as other alerts.
- Honest limits: a guest who clears browser data or uses another phone cannot find the order (no tracking link by SMS or WhatsApp; that needs a Meta template); "Ready" for takeaway means every dish is marked ready in the kitchen; rider position is not shown on this page.
## S5d. Tally expense vouchers
- `GET /api/v1/books/tally-expenses.xml?outletId&from&to` (OWNER, ACCOUNTANT) and file 10 of the CA pack: one Tally Payment voucher per active expense (cancelled ones are left out). Debits the expense category ledger (amount minus GST) and "Input GST" (the GST part); credits the Cash ledger from Tally names for cash, and "Bank account" for UPI, card and bank.
- Honest limits: the ledger names "Input GST" and "Bank account" and the category names are fixed (not yet editable in Tally names), and the ledgers must already exist in Tally. Not tested against a real Tally; the XML follows the same format as the sales file that has been in use. Vendor bills on credit (purchasing) and customer payments received are still not exported.

## S6. Place search, coupons table, central menu wording
- Delivery charges (restaurant location and "Try it" customer location) and the delivery address form now have "Search place": type a name or area, press Search, pick the right result; the pin box is filled with latitude, longitude. It uses OpenStreetMap's free search from the browser, one request per press (its usage rules forbid search-as-you-type). OpenStreetMap lists fewer shops than Google; a manual pin or Google link still works. Google Places would need a Google API key held on the server (not set up).
- Coupons list is the shared sortable, paginated table.
- Central menu: the old text promised "when you add another outlet", but there is no way to add an outlet inside the app, and the whole UI works on the first outlet (`outlets[0]`). The wording now says so. Real multi-outlet (add outlet, outlet switcher on every screen) is a separate, larger piece of work.
- Rider location: the site header `Permissions-Policy: geolocation=()` in `frontend/public/_headers` blocks location (and `microphone=()` blocks Ask Galla voice) whatever the browser setting is. Needs `geolocation=(self)` and `microphone=(self)`; waiting for the owner's go-ahead because it is a deploy config file.

## Finish-up round (2026-12-29)
- Built: rate limit on the public order webhook (120 calls a minute per integration account, in memory, answers 429); two more owner alerts (`REPEAT_VOID`: one person voided 3 or more bills in an hour; `ONLINE_WAIT`: a platform order unanswered for 3 minutes, only while it can still be accepted), migration V044; stock expiry dates (Stock → Expiry dates; migration V045 adds `stock_expiry_lots`, table count 155; endpoints `/api/v1/inventory/expiry`).
- Honest limits: backend verified by CI only. Expiry batches are a written list: they do not change the stock count and there is no expiry email yet. The red/amber status is worked out in the outlet's time zone. Alerts follow the existing owner-alert switches (void alerts on = repeated-void on).
- Already existed (older lines above are out of date): the nav badge for waiting online orders, the price-change report and the variance report (Stock → Reports).
- Still not built: day-not-closed alert, captain app, self-order kiosk, staff attendance, wallet/gift cards, customer messages, time-of-day menus, user-selectable Hindi staff screens, on-screen number pad, multi-outlet switcher, real Zomato/Swiggy adapter (blocked), performance work beyond PERFORMANCE.md (nothing measured on the live server).

## Scale audit (2026-12-29): see docs/SCALE.md
- V046 adds 43 indexes (child lookups by parent id and time indexes for the minute-by-minute jobs). Measured locally: 69 ms to 0.03 ms for one lookup on 1.5 million rows. Nothing was measured on the live server.
- Needs you: set `GALLA_ACCESS_CACHE_SECONDS=5`, raise `DB_POOL`, and move to a bigger server before real volume; 10,000 restaurants is thousands of requests a second.
