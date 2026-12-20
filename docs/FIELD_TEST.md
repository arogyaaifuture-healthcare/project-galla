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

## B2. Coupons, free bills and tips (new)
- [ ] Menu > Coupons > New coupon (say 10% up to 50, minimum bill 300). On a bill, type the code and press Apply coupon: the total drops. A wrong or expired code gives a clear message and the bill returns to normal.
- [ ] Try the coupon on a bill below the minimum, and with a manual discount already chosen: both are refused with a reason.
- [ ] Set "uses per guest" to 1. Without a phone number it asks for one; use it once with a phone, the second time it says the guest has used it. Void the first bill: the use comes back.
- [ ] Make a bill free (Complimentary, choose a reason). As a cashier it asks for a manager PIN. The bill is paid at once, total 0, and no payment is asked.
- [ ] Reports: free bills, coupons and tips appear under "Free bills, coupons and tips" and do not inflate sales or discounts.
- [ ] Settings > Everyday billing: turn Tips on. At payment, choose 10% and pay cash with the exact bill + tip: no change. Check Shifts & cash counts the cash tip in the drawer.
- [ ] Pay a bill by UPI with a tip: the QR amount is bill + tip.
- [ ] Internet off: tips work; coupons and free bills say they need the internet.

## B3. Refunds and credit notes (new)
- [ ] Pay a bill in cash. Open it, tap Refund, give back one item with a reason. A credit note (CN-...) shows; Print works.
- [ ] As a cashier the same needs a manager PIN. Wrong PIN is refused.
- [ ] Refund the rest of the bill: the total equals the bill exactly. Try more: it is refused.
- [ ] A cash refund lowers the expected cash of the open shift. Card/UPI refund asks for a reference.
- [ ] A bill with a refund can no longer be voided. Reports show refunds for the day.

## B4. Packaging, open items, combos (new)
- [ ] Settings: packaging per item (set a charge on an item in Menu tools) for takeaway. A takeaway bill shows a Packaging charge line; a dine-in bill does not.
- [ ] Flat packaging: only one charge per order, even if the bill is split; a voided bill's charge comes back on the new bill.
- [ ] Open item: switch it on in Billing settings; a manager adds "Special lassi" with a price; a cashier is refused until allowed. A price over the limit is refused. "Save to menu" adds it to the menu.
- [ ] Combo: in Menu tools choose Make combo, add parts. Add the combo to an order; the order shows one line. Send to kitchen: the kitchen sees the parts. The bill total equals the combo price plus tax.
- [ ] Reports: packaging and open items show in the extras card.

## B5. Customer QR on the table (new, off until you switch it on)
- [ ] Setup, Table QR ordering: choose "Guests order, staff accept first". Create QR for a table, Show QR, Print.
- [ ] Scan it with a guest phone (no sign-in). The menu opens with the restaurant, outlet and table name. Only items served now and not marked out of stock appear.
- [ ] Add an item with a size and an add-on, change the quantity, add a note, Send order. The guest sees "waiting for the staff".
- [ ] On the counter, "Guest orders waiting" appears within 15 seconds. Accept: the kitchen gets the order and the table shows it. The guest page changes to accepted.
- [ ] Turn one down with a reason. The guest sees that it was not taken.
- [ ] Switch to "straight to the kitchen". An order goes to the kitchen at once. If the table has items not yet sent, or its bill is made, the order waits for staff instead.
- [ ] Make a new code for a table: the old printed QR stops working. Switch the mode to Off: the QR page says ordering is not on.
- [ ] Try sending many orders quickly: the page asks the guest to wait.

## B6. Live kitchen screen (new)
- [ ] Open the kitchen board on a tablet. Send an order from the counter: the ticket and sound appear within about 2 seconds, without waiting for the 5-second refresh.
- [ ] Bump, recall, cancel an item and move a table from the counter: the kitchen board follows within about 2 seconds.
- [ ] Switch the tablet's Wi-Fi off for a minute and on again: the board catches up by itself. The footer says it updates live, or every 5 seconds if the live link drops.
- [ ] Leave the board open for an hour in a busy service: no slowdown at the counter.

## B7. Automatic WhatsApp (only after docs/WHATSAPP_META_SETUP.md is done)
- [ ] Setup shows "Not connected yet" before the server settings, and the switch after them.
- [ ] Switch it on for the outlet. At billing, tick consent, tap Send automatically: the line shows Waiting, then Sent, Delivered, Read on your own phone.
- [ ] The message looks like the approved template (name, restaurant, amount, date, link, feedback line). The link opens the bill.
- [ ] A number without consent is refused. A landline asks for confirmation. Sending twice to the same number says it was already sent.
- [ ] Wrong token or unapproved template: the line says Could not be sent with the reason, and no crash at the counter.

## B8. Stock (new, slice I1)
- [ ] Stock page: add 5 real items (for example paneer in kg, milk in litres, eggs by the crate with 30 pieces, a soft drink by the case).
- [ ] Opening stock for each: the quantity in stock now and the price you paid per kg, litre or crate. The worth looks right.
- [ ] Record a wastage (spilled 200 g). Quantity drops and it shows under Wastage and adjustments with a number.
- [ ] Adjust: add found stock, remove a counting mistake. Try a wastage worth more than the limit as a stock-keeper login: it asks for an owner or manager.
- [ ] Set a reorder level above the current stock: the item shows Low and appears under Running low.
- [ ] History shows every change with who and when is in the Activity page.

## B9. Recipes and automatic stock (new, slice I2)
- [ ] Stock > Recipes: add a recipe for one dish (for example 150 g paneer, 10% wastage). The cost and % of price look right.
- [ ] Take 3 of that dish, pay the bill. Stock drops by 500 g (3 x 150 / 0.9). History shows "Used in sale".
- [ ] Void that bill (owner). The 500 g comes back.
- [ ] Refund one portion with "put back in stock" ticked: 166.7 g comes back. Refund without the tick: nothing comes back.
- [ ] Sell a dish with no recipe: the bill works, and the dish shows under "Sold without a recipe".
- [ ] Change the recipe quantity. A bill made before the change still uses the old quantity.

## B10. Buying (new, slice I3)
- [ ] Stock > Buying > Orders: make an order for 5 kg paneer at 84, mark it as sent.
- [ ] Receive goods against it: 2 kg, with the vendor's invoice number. Stock rises by 2000 g and the order shows "Part received".
- [ ] Receive the other 3 kg at a much higher price: a price warning shows on the line, the order shows "Received".
- [ ] Enter the same invoice number again: refused as a duplicate.
- [ ] Pay vendors: you owe the invoice total. Record a part payment: the amount owed drops. Void the payment: it comes back.
- [ ] Return 1 kg to the vendor: stock drops and the vendor's credit shows.
- [ ] Void a receipt (owner): the stock goes back down; with payments recorded it is refused.

## B11. Stock counts and reports (new, slice I4)
- [ ] Stock > Counts: start a count of all items, enter what is on the shelf, submit.
- [ ] Sign in as a different manager and approve: stock matches what you counted. The same person approving is refused.
- [ ] Start a count with "hide system quantities": the quantities are hidden until you submit.
- [ ] Stock > Reports: each report loads, and "Download CSV" opens correctly in a spreadsheet.

## C. WhatsApp bill (on a real phone)
- [ ] After payment: Send bill on WhatsApp. Tick consent, tap Share. WhatsApp opens with the message ready (guest name, amount, date, link).
- [ ] Send it to your own phone. Open the link: the bill matches, no phone number or staff name is shown.
- [ ] Void a bill, open its old link: it says VOID.
- [ ] Ask for a link only (no number): QR scans and opens the bill.

## B12. Guests (customers, on account, points, reservations, tokens)
- [ ] Add a customer from Guests. On a bill, "Add customer" finds them by phone; or type a new name and phone there.
- [ ] Give the customer a credit limit. Pay a bill "On account": the amount shows as owed. Try a bill above the limit: it is refused with a clear message.
- [ ] In Guests, record the customer paying part of what they owe in cash. The owed amount goes down and the cash shows in that cashier's shift.
- [ ] Switch loyalty on (Guests, Loyalty points). Pay a bill in full: points appear. On a later bill choose "Points" and "Use as many as allowed".
- [ ] Void a paid test bill: the points and the amount owed for it go back.
- [ ] Book a reservation for a table, then try booking the same table at an overlapping time: it is refused. Confirm, seat and cancel (with a reason) one.
- [ ] Make a takeaway order. Open "Token display" on a second screen: it shows PREPARING, then READY once the kitchen marks it ready, then vanishes when served.

## B13. Delivery and riders
- [ ] Delivery > Delivery charges: set the restaurant location, pick "Distance bands", add 2 bands, use "Try it" with a customer location. Check the charge and distance look right (distance is a straight line times the road factor).
- [ ] Add a rider with a login (Staff > Rider role) and a partner rider.
- [ ] Make a delivery order, add the address and a map pin, make the bill: the delivery charge line appears once.
- [ ] Try an address beyond the delivery radius: the bill is refused; a manager sets the charge ("Set charge" on the board) and the bill works.
- [ ] Walk one delivery: Start preparing, Ready, Assign rider, rider signs in on a phone and presses "Start sharing location", "I picked it up", then Delivered. The rider shows free again.
- [ ] Open the "Copy tracking link" on another phone: it shows steps, the rider's first name and minutes away, and no customer name or phone. After delivery it still opens for 2 hours, then says expired.
- [ ] Check the link opens at all after the deploy (the website must serve the app for /track/ paths).

## D. Offline (follow docs/OFFLINE_GO_LIVE.md)
- [ ] Switch the internet off on the counter. Take an order, make a bill, take cash. Switch it on: it syncs and shows no duplicates.
- [ ] If "Cashiers must open a shift" is on, offline payments are refused with a clear message; with it off they work.

## E. Notes
Counter device and browser:
Printer model and paper width:
Anything slow or confusing:

## B14. Billing leftovers (barcode, customer display, central menu)
1. Menu tools → type a barcode (e.g. 8901234) against an item; typing the same barcode on a second item must be refused with "already has barcode".
2. On the order screen, scan that barcode with a real scanner into the search box: the item is added once and a short beep plays. Type slowly by hand: nothing is added. **Note the scanner model; the 35 ms rule is not yet verified.**
3. Press "Customer display": a second window opens. Move it to the second screen. Adding items on the order screen updates it; opening the bill shows a note about taxes; paying shows "Thank you". It must never show a name or phone.
4. (Owners with two outlets) Central menu: pick the master, tick the other outlet, Preview, then Publish. Change a price at the other outlet, change the master price, publish again: the outlet's price stays and the item is listed under "Changed by an outlet"; "Reset to master" brings the master price back.
5. Day close / reports: the extras card shows customer credit charged, settled and still owed.

## Ask Galla (after the AI key or model is set on the server)
1. Insights → Ask Galla shows a text box (if it does not, the server settings are not applied).
2. Ask "Aaj ki sale kitni thi?" then "Which item sold the most this week?". Compare the table with Reports; the figures must match exactly.
3. Ask something it cannot know ("what will the weather be?"). It must say it cannot, with no figures.
4. Ask in Hindi using the microphone (Chrome). Check the words come out right.
5. Stop the AI service or use a wrong key: the page must show a friendly message and the quick questions must still work.
