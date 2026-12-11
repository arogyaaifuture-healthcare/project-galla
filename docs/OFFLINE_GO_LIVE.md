# Offline billing: go-live checklist (do this on a real counter)

Everything about offline billing so far is proven by automated tests only. Before a restaurant relies on it, do the checks below once, on the real counter PC/tablet, the real printer and the real internet connection. Tick each line; write the date and who did it.

## 1. Set up
- [ ] Owner opens **Terminals**, adds the counter (name + bill letter) and gets the pairing code.
- [ ] On the counter: sign in, open **Terminals**, type the code. The page says "This device is now …".
- [ ] **Settings → Billing without internet**: your quick PIN is set. Another cashier signs in once on this counter and sets theirs.
- [ ] **Offline billing rules** on the Terminals page show the hours you want (default 72).
- [ ] If you use a print agent: it runs on this PC with `GALLA_LOCAL_TOKEN`, `GALLA_ALLOWED_ORIGINS` (the Galla address), `GALLA_BILL_PRINTER`, `GALLA_KOT_PRINTER`; the token is pasted in Settings → "Printing without internet" and the page says "The print agent answered".
- [ ] The Galla address was opened at least once online after pairing (so the app and the saved menu are stored).

## 2. Unplug the internet (Wi-Fi off / cable out) and work a normal service
- [ ] The top shows "No internet…". Orders, KOT, bill, cash, card and **UPI QR** all work.
- [ ] KOT and bill print (agent or print dialog). A reprint says DUPLICATE.
- [ ] The bill number looks like `C-2026-27-000123` (your letter) and never repeats.
- [ ] Voiding a bill, cancelling a sent item/order and moving a table are greyed out with the reason "Needs the internet".
- [ ] Switch cashier with the quick PIN; bills show the right person. Five wrong PINs switch that PIN off.
- [ ] Leave the counter 10 minutes: it asks for the PIN.
- [ ] Reload the page and close/reopen the browser: orders and bills are still there.

## 3. Reconnect
- [ ] The counter sends everything on its own; the banner clears. Send now works too.
- [ ] In Galla (another device) the orders show `#45 · C-12` (Galla's number and the counter's), totals equal the printed bills.
- [ ] Press Send now twice: no duplicate orders or bills.
- [ ] Terminals page: nothing under "Offline orders to check" you cannot explain; "Missing bill numbers" is empty.
- [ ] Day close page: no warning about unsent orders or missing numbers.

## 4. Things to try on purpose
- [ ] Unsent for more than 1 hour: banner turns amber; more than 12 hours: red.
- [ ] Sign out with unsent orders: a cashier is stopped, an owner can download the file first.
- [ ] Clear the browser data of the counter, pair again with a new code: the next bill number is past every number printed (a "Missing bill numbers" line appears for the owner to explain).
- [ ] Switch a counter off in Terminals, then "Import unsent orders file" with the file it downloaded (within 7 days).
- [ ] Stay offline past the hours limit: billing pauses with a clear message, unsent orders stay safe.
- [ ] Set the device clock 1 hour wrong: Galla shows the clock warning.

## 5. Known limits (tell the restaurant)
- UPI offline shows the restaurant's own QR and the cashier confirms the credit by hand; Galla cannot verify it. Same as online manual confirmation.
- Price rules, happy hours and menu times are not applied offline (the saved list price is used; Galla flags a difference when it syncs).
- The orders list offline shows only orders made on this counter.
- Offline hours are counted from the first time the counter lost the internet.
- Offline shifts, coupons, "on account" payments, WhatsApp bills and stock deduction are not available offline (those features are not built yet).
- Saved data is not encrypted on the device (decision pending). The quick-PIN hash uses 600,000 rounds, a placeholder to re-check before go-live.
- Whether every browser lets a secure page talk to the print agent on 127.0.0.1 is not verified: test on your own devices; if blocked, the print dialog is used.
- Browser end-to-end tests (E2E 28–33) are not written; this checklist replaces them until then.
