# Galla roadmap — everything pending, in one place (2026-12-08)

Built from `docs/PENDING.md`, `docs/TECHNICAL_PLAN.md` v1.4 and every request made in the chat. Statuses were checked against the code on `main`, not remembered. **One rule for every item: user friendly first.** If a cashier needs training for a screen, the screen is wrong.

## 1. Done and on main
Billing and tables, KOT and kitchen board, GST, UPI QR, printing, reports, day close, staff roles and activity log, subscription and approval flow, ready-made starter menus, Zomato/Swiggy inbox (fake platform only), price rules (by time, table, area, percent off/extra), menu times (breakfast/lunch/dinner), grouped top bar and scrolling sidebar, password reset by emailed code, home page with contact (call, WhatsApp, email), true feature list on the home page.

## 2. Pending, in the order we will do them
| # | Item | State today | Notes |
|---|---|---|---|
| 1 | **Offline billing (2O)**: keep taking orders, KOTs, bills and cash when the internet drops; sync later without duplicates | **Built, in testing** (all slices below except the items under 7). Verified by automated tests only; not yet tried on a real counter with the internet unplugged | Chosen first by you. Plan section 24. Riskiest item, so it ships in small slices (see section 3) |
| 2 | **WhatsApp bill**: cashier types customer name and mobile at billing, bill goes to that WhatsApp number | **Slice A built (manual share)**; Slice B not built | Plan section 23. Slice A (done): cashier ticks guest consent, WhatsApp opens with the bill link ready, public bill page `/b/<token>`, QR, revoke, 410 when expired. Needs no Meta account. Not yet tried on a real phone; "PDF" is the browser's print or save-as-PDF, not a server PDF; phone check is a careful rule-based check, not libphonenumber. Original note: Slice A needs nothing from Meta: a `wa.me` share link plus a public bill page. Slice B (automatic send) needs a Meta Business account and an approved template. Customer consent is recorded |
| 3 | **WhatsApp ordering**: customer says hi on the restaurant number, gets the menu with prices, orders, order lands on the order screens | Not built | Needs Meta account and a number used only for the API (it cannot stay on the normal WhatsApp app). Built behind an off switch |
| 4 | Everyday billing leftovers (plan section 25). **Done: cashier shifts and cash movements (H2); coupons, complimentary (NC) bills and tips (H3); credit notes and refunds (H4); automatic WhatsApp bill send (H7, code built, off until Meta is set up), live kitchen screens (H8), customer QR on the table (H6, off until switched on), packaging charge, open items and combos (H5).** Credit ledger / on-account is built (PR A). Still open: kitchen expo view, barcode, customer display, central menu publish, report keys, screens S18–S26 | Not built | One PR per item. Owner still to confirm starter-menu prices |
| 5 | **Inventory (plan section 26)**: stock, recipes, purchases, vendors, counts | **Slice I1 built**: stock items, units and pack sizes, categories, vendors, opening stock, wastage, adjustments, low-stock list, Stock screen. **Slice I2 built**: recipes (dish, size, add-on), automatic deduction on payment, reversal on void and restocked refund, no-recipe report. **Slice I3 built**: purchase orders, goods received (adds stock at actual cost, price-jump warning), vendor payments against invoices, payables with ageing, returns to vendor. **Slice I4 built** (counts and reports). Not built: transfers between outlets and prep-item production. | Must be simple. The V014 ledger and cost triggers are the base; billing only gains a safe stock hook (I2) |
| 6 | Customers, loyalty, table reservations, token numbers and "order ready" display (plan section 30) | **Built (PR A, backend verified by CI only, not tried at a real counter)**: customers with phone search, credit limit and "pay later" (on account) with dues settlement, loyalty points (earn, use, expiry, take-back on void/refund), table reservations with double-booking protection, takeaway token board | Loyalty and reservations were moved into scope in v1.4. Limits in PENDING.md "Guests (PR A)" |
| 7 | Delivery: riders, rider page, live map tracking, customer tracking link (plan section 11) | **Built (PR B; verified by CI only, not tried in the field)**: charge rules on the bill, riders, delivery board, rider page, customer tracking link. Not built: live map picture, customer WhatsApp/SMS messages, partner rider apps. See PENDING.md "Delivery and riders" | |
| 8 | Kitchen leftovers | Not built | Live push instead of polling (SSE), mark out-of-stock from the kitchen screen, average prep time, combo lines |
| 9 | Online orders leftovers | Partly | Real Zomato/Swiggy adapter and pilot are **blocked on platform approval** (nothing to build until you have it). Browser E2E 51–55 against the fake platform, rate limit on the webhook route, platform name on kitchen tickets, nav badge for waiting online orders |
| 10 | Compliance, registers, exports, languages, data management (plan section 28) and the Hindi/English switch beyond bills | Mostly not built | |
| 11 | Housekeeping | | Per-IP limit on password-reset requests; browser E2E for forgot password and menu times; deployment docs still describe Oracle (production is AWS + Cloudflare); measure slow tab switching on the live site; plan-document version bump |

## 3. Offline mode, how it will be delivered (small, safe slices)
1. **Installable app + cached screens** so the site opens with no internet (service worker). No behaviour change online.
2. **Local copy of the menu, tables and price rules** on the terminal, refreshed whenever online.
3. **Offline order taking and KOT** with a local queue and the same bill calculator the server uses (tested against the same golden vectors).
4. **Offline bill and cash payment**, own bill-number series per terminal so numbers never clash.
5. **Sync**: replay the queue when the internet returns, safely repeatable, with a clear list for anything that needs a person (e.g. same table used on two terminals).
6. **Offline printing** through the print agent on the local network.
7. **Built in the completion slice:** quick PIN to switch cashier, printing through the print agent with no internet, a screen for gaps in bill numbers (owner explains each), UPI offline with the restaurant's own QR, blocking and flagging a deactivated cashier's bills, a late-sync rule for a closed day, a per-caller limit on the public pairing address, re-pairing that never reuses a number, offline rules per outlet, import of a switched-off counter's unsent file, update of the app waits until nothing is unsent.
8. **Still not built (honest list):** offline shifts (a restaurant that requires a cash shift cannot take payments offline), coupons and complimentary bills offline (they need the server for limits and manager approval; tips do work offline, without naming a staff member), on-account payments offline, offline stock deduction, price rules and menu times offline (the saved list price is used and the server flags a difference), local data encryption, browser end-to-end tests. Manual checks: `docs/OFFLINE_GO_LIVE.md`.
Each slice is released only when its tests pass, and the screen always shows plainly: Online, Working offline, Syncing, Needs attention.

## 4. What only you can do
Set `GALLA_INTEGRATION_KEY`; apply for Zomato/Swiggy access and share their documents; choose a pilot restaurant; test kitchen-tablet sound; free disk space on EC2; live smoke test; platform UPI ID; SMTP credentials (password reset and reports emails do not reach inboxes until set); Meta WhatsApp Business account; confirm starter-menu prices; decide plan prices (₹4,999 yearly is a placeholder).

## 5. Why a restaurant would choose Galla over Petpooja (to be proven, not claimed)
From public reviews and vendor pages read today (Capterra, G2, a competitor's blog; vendor claims are unverified):
- Reviewers of Petpooja praise ease and support but also say: the order screen is "not user friendly", it slows at peak hours, add-on modules and advanced plans cost more, menu updates are manual, inventory is hard to learn.
- Useful features such as kitchen display, QR ordering, loyalty and WhatsApp sit in higher-priced plans on at least one competitor's own comparison.

So the ideas worth building, all aimed at "simple and included":
1. **Speed and simplicity as the headline**: a cashier can bill with no training; every screen tested at phone, tablet and counter sizes.
2. **Offline that really works** (item 1 above), shown plainly on screen.
3. **WhatsApp bill and WhatsApp ordering** in the base product (items 2 and 3).
4. **Customer QR on the table**: guest scans, sees the menu, orders, the order reaches the kitchen. Not in the plan yet. Proposed after WhatsApp ordering; reuses the same cart and order code.
5. **Set up in minutes**: starter menus already exist; add menu import from a photo/sheet later.
6. **One honest price with nothing locked behind add-ons** (your pricing decision).
7. **Owner's daily message**: sales, top items, cash difference, what needs attention, sent on WhatsApp or email (end-of-day email exists; WhatsApp version follows item 2).
Items 4–7 are suggestions for you to accept, change or drop. They are not started.
