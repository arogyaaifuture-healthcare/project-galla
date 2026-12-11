# Field test checklist (H1): do this once at a real counter, with a real phone

Write PASS or FAIL next to each line and send the list back. Anything FAIL becomes the first fix.

## A. Billing basics (5 minutes)
- [ ] Sign in as cashier. Open a table, add 3 items, send to kitchen. The kitchen screen shows it.
- [ ] Make the bill. Totals and GST match what you work out by hand.
- [ ] Pay part in cash and part by UPI QR (a real small payment). The bill shows paid.
- [ ] Print the bill on the real printer. Paper width and layout look right.

## B. Shifts and cash (new)
- [ ] Shifts & cash > Open shift with the real cash in the drawer.
- [ ] Take one cash bill with change, one card bill. Shift page shows cash payments = the amount applied to the bill (not the cash handed over).
- [ ] Record Cash out (petty cash) and Moved to safe. Both appear in the list.
- [ ] Close shift with the exact count: no note asked. Open another shift, close it with a wrong count: it asks why, then shows Short or Over.
- [ ] Day close is refused while a shift is open, and works after closing it.
- [ ] Settings > Everyday billing > "Cashiers must open a shift": turn it on. A cashier with no shift cannot take payment and is told to open one.

## C. WhatsApp bill (on a real phone)
- [ ] After payment: Send bill on WhatsApp. Tick consent, tap Share. WhatsApp opens with the message ready (guest name, amount, date, link).
- [ ] Send it to your own phone. Open the link: the bill matches, no phone number or staff name is shown.
- [ ] Void a bill, open its old link: it says VOID.
- [ ] Ask for a link only (no number): QR scans and opens the bill.

## D. Offline (follow docs/OFFLINE_GO_LIVE.md)
- [ ] Switch the internet off on the counter. Take an order, make a bill, take cash. Switch it on: it syncs and shows no duplicates.
- [ ] If "Cashiers must open a shift" is on, offline payments are refused with a clear message; with it off they work.

## E. Notes
Counter device and browser:
Printer model and paper width:
Anything slow or confusing:
