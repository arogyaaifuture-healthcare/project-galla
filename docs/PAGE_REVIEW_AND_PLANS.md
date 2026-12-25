# Page review (Dec 24) and plans

What was checked page by page, what changed in this PR, and what is planned but not built. Nothing here claims a Zomato, Swiggy or WhatsApp-ordering connection that does not exist.

## Checked, no change needed
- **Kitchen**: already updates live (`/kitchen/board/live`, a long request answered the moment the board changes) with a 5-second refresh as backup. Tickets, timers, sound, Expo view and keyboard keys exist.
- **Table-wise price**: done (Price rules: areas and tables; override, % off, % more; table picker in the tester).
- **Accounting**: Day book, Profit and loss, Cash and bank, Dues, Expenses, GST registers, HSN and credit notes, all in paged tables.
- Display token, Shifts and cash, Reports, Staff, Subscription, Activity, Help: no defect found by reading the code. A real counter test is still the best check.

## Changed in this PR
- Order-direct "Print or save as PDF" button is a normal small button.
- Riders: a proper table (name, phone, vehicle, type, location-sharing login, current status, actions) with a summary line.
- Guests: "Export CSV" on Customers; the Loyalty form is grouped into Earning and Using points with a live example.
- Stock: long lists (All stock, Wastage records, Reports) are shown 25 per page.
- Online orders: the heading now says where each order arrives; the Own-link tab shows a count of waiting orders, and the Inbox shows a banner when any wait; "What is item mapping?" and "What is reconciliation?" notes.
- Daily review pop-up (owners): until the restaurant has sent any feedback it appears once a day; closing it brings it back the next day. It has a tick-box "you may show my words on the home page".
- Home page reviews: approved reviews appear in the review section. A review is public only if the restaurant ticked the box, the Galla team pressed Approve (Platform console, Feedback), the rating is 4 or 5 and it has a comment. Until one exists, the labelled sample reviews stay.
- Migration V042 adds two columns to `feedback` (`show_publicly`, `approved`); no new table.

## Plan: WhatsApp ordering ("Hi" returns the menu link)
Today the server only receives Meta's delivery receipts at `/public/whatsapp/webhook`. Inbound messages are not handled.
1. Owner creates the Meta business account and a WhatsApp number (the keys go to the server environment only, never into chat or code).
2. Each outlet is linked to its WhatsApp number (phone-number id stored per outlet).
3. The webhook reads an inbound text, finds the outlet by the receiving number id, and replies with the outlet's own-order link (`/order/<slug>`) in a message. Replies inside 24 hours of a customer message are free-form; anything later needs an approved template.
4. Orders are placed on the existing own-link page (cash or UPI at pickup or delivery, no gateway), so they land in the existing "Your own link" list.
5. Tests: signed-webhook fixtures (no real Meta calls), unknown number, opt-out words, rate limit per sender.
Needs from the owner: Meta account, number, approved template, app secret, verify token.

## Plan: one inbox for own link, Zomato and Swiggy
Own-link orders and platform orders are stored separately today. Step 1 (done here) is the count and banner. Step 2: a combined list in the Inbox with a source tag (Own link / Zomato / Swiggy). Platform orders only flow in after the platform or an aggregator partner gives access; the choice of partner is open.

## Not built (needs a decision)
- Staff restricted to chosen outlets (needs a check in every outlet endpoint, with tests per role).
- Combined multi-outlet item reports.
- Performance work (short server cache, fewer polls) once the server measurements are in. The free AWS tier is a likely limit.
- Offline mode check on a real counter.

## Stock alerts, variance and transfers (second batch)
- **Price and margin alerts** (Stock → Reports): ingredients whose latest purchase cost 5% or more than the one before (shown per kg or litre, with the dishes whose recipe uses them) and dishes whose margin (price less recipe cost, as a share of price) is under a chosen percentage (default 60, remembered in the browser). Only dishes with a full recipe cost are judged.
- **Stock variance** (Stock → Reports): per ingredient for chosen dates: start, bought, transfers in and out, used by sales, wasted, what counts or adjustments added or took away ("not explained"), and the end figure. Items are marked Check when a count found 5% or more missing. It stays empty of "not explained" until stock is counted. Pick another outlet at the top to see that outlet.
- **Transfers**: when less arrives than was sent, the receiving outlet picks damaged, missing or another reason (kept on the transfer, shown under Details). Migration V043.
- **Bugs fixed**: receiving 0 of an item was treated as "arrived in full"; the Food-safety report and platform Invoices used UTC for "today" (yesterday in India from midnight to 5:30 am); only owners can allow feedback on the home page; cash change could vanish because of floating-point rounding.
- **Not built**: ready-time estimate from kitchen load and a pickup capacity limit for the own link. Item pause already works (an unavailable menu item is not offered on the link).
