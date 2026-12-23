# Food safety log, win-back, photo to menu, own-order page, screen sizes

## Food safety log (Insights → Food safety, V041)
- Owners and managers set up daily checks (tick) and temperature checks (a safe range, e.g. fridge 0 to 5 °C). Kitchen, cashier and captain staff log them.
- A temperature outside the range is accepted only with a note saying what was done (`CORRECTIVE_ACTION_REQUIRED`).
- Licences and documents (FSSAI, pest control...) show Valid, Expires soon (30 days) or Expired.
- The inspection report for a date range prints, or saves as PDF, from the browser. English and Hindi.
- Starter checks are suggestions the owner edits. **This is record-keeping. It is not an FSSAI certificate and does not certify compliance.**
- API: `GET /compliance/today`, `POST/DELETE /compliance/tasks`, `POST /compliance/tasks/{id}/log`, `POST/DELETE /compliance/documents`, `GET /compliance/report`. Tables: `compliance_tasks`, `compliance_logs`, `compliance_documents`.

## Win-back
- Online orders → Your own link: printable "Order direct" cards (4 per page) and small stickers (12 per page) with the QR of the own link. An offer line is printed only if the owner types one.
- Guests → Win back (owner, manager): `GET /customers/lapsed?days=30|60|90` lists saved customers whose last paid visit is older than that, with visits and spend. Each row opens WhatsApp click-to-chat with a message the owner edits; CSV download. **Galla sends nothing itself**: the owner messages one customer at a time from their own WhatsApp, so no Meta account is needed. Only customers saved on counter orders appear (own-link orders are not yet linked to customers).

## Photo to menu (Menu tools)
- The browser shrinks the photo (1600 px, JPEG) and sends it to `POST /menu/photo-import`. The AI returns a draft (sections, dishes, prices, veg flag). The owner edits or unticks every line; only then does the browser create the categories and items through the normal menu endpoints (same validation and audit).
- The server parses the reply strictly: only dishes with a name and a price from 0 to 100000 pass, at most 300 items. Text inside a photo is treated as data.
- Limit: 6 reads per restaurant per hour (`galla.ai.max-menu-photos-per-hour`).
- Needs the AI settings on the server (`GALLA_AI_ENABLED`, `GALLA_AI_API_KEY`, and a model that can read images). With AI off the screen says so and the rest of the menu tools still work. The key is never in code, logs or the database; the picture is not stored or logged.

## Own ordering page
- Light page: a hero with the name and details, sticky category chips, a dish grid, the basket beside the menu on laptops and a "View basket" bar on phones.

## Screen sizes
- On windows shorter than 820 px or narrower than 1280 px (above 900 px wide) the whole page scrolls instead of only an inner box. On touch screens inputs are 16 px and buttons at least 44 px tall. The cashier order screen is not changed.
- The Rider page lists location checks (secure connection, permission, live deliveries). A partner rider shows a note that there is no live location.
