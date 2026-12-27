# Photo to menu: switching it on with a free AI

Menu tools → **Photo to menu**: the owner chooses one or more photos of the printed menu, Galla copies the dishes and prices, the owner checks the list, and one click adds them to that restaurant's menu.

It needs an AI that can read pictures. It is **off until the server has a key**, which is why the page says "not switched on for this server yet".

## Free option: Google Gemini (free tier)

1. Sign in at Google AI Studio (aistudio.google.com) with a Google account and create an API key. No card is needed for the free tier.
2. In AI Studio pick a current **Flash** model that is marked free of charge, and copy its model id exactly.
3. Put these on the **server environment** (never in code, chat or the database), then restart the backend:
   - `GALLA_AI_MENU_API_KEY` = the key
   - `GALLA_AI_MENU_MODEL` = the model id
   - Optional: `GALLA_AI_MENU_REASONING_EFFORT` = `none`, only for a 2.5-series Flash model, if long menus come back cut off. Leave it unset otherwise (the newer models cannot switch thinking off).
   - Optional: `GALLA_AI_MENU_API_BASE` (defaults to Google's OpenAI-compatible address) and `GALLA_AI_MENU_PROVIDER` (`openai` by default, or `anthropic`).

These settings are used **only for menu photos**. Ask Galla and every other AI feature keep using `GALLA_AI_*` (off unless you set it), so no sales figures ever go to the free service.

## What to know about the free tier

- Google's free tier has small daily and per-minute limits, and on it Google may use what is sent to improve its products. A menu photo holds no customer data, which is why it is the right thing to send there. Do not point Ask Galla at the free tier.
- Galla allows 15 photos per restaurant per hour (`galla.ai.max-menu-photos-per-hour`).
- If the limits become a problem, put a paid key in the same two variables. Nothing else changes.

## What can be uploaded

Photos (JPG, PNG, WebP; one or several pages) and **PDF menus** (the first 8 pages, drawn into pictures in the browser; the PDF code loads only when a PDF is chosen). A file the browser cannot open (for example some HEIC photos) is named in a message and the rest still go through. The pages are shown above the list so the owner can compare.

## Menus that already exist

When the new menu has a dish that is already on the restaurant's menu (same name, in the same section if the name is not unique):
- **Different price** → the price is updated, and *only* the price. The name, section, type and on/off switch of the dish are not touched. The line shows `Price ₹200 → ₹220` and `was ₹200`.
- **Same price** → left alone.
- **Switched off on the menu, or several dishes with the same name** → left alone and explained.
- A price the reader was unsure of (marked Check) is not ticked: the owner looks, then ticks it.
- Nothing is saved until the owner clicks the button, which says exactly how many dishes it will add and how many prices it will change.

## How accuracy is protected

- The reader is told to copy exactly what is printed, never to add, guess, translate or correct anything.
- A dish with no printed price is skipped. A dish with sizes (Half/Full) becomes one line per size, never one guessed price.
- Veg / non-veg is set only when the menu itself shows it (a mark, a dot, a heading); otherwise it is left for the owner.
- Lines the reader was unsure of are marked **Check** and highlighted.
- Dishes already on the menu, or read twice from overlapping pages, are listed but left unticked.
- Nothing is saved until the owner clicks Add. The server also rejects bad prices, empty names and more than 300 dishes.

## Tilted, sideways or upside-down photos

- Photos are straightened by the browser using the camera's own orientation tag, then sent at 1600 px with a little extra contrast for dim or faded prints.
- The reader is told the picture may be rotated, tilted or taken at an angle, and to mark any word it still cannot read as **Check** rather than skip or guess it.
- If a page is still sideways or upside down, press **Turn** under that page's picture. It turns that page a quarter turn clockwise and reads only that page again; lines from other pages and your edits to them stay.
- Galla does not flatten a strongly angled or curved photo. For those, retake the picture straight on.

## Dish descriptions

If the menu prints a line about a dish (ingredients, sauce, how it is made), it is copied exactly as printed into an editable Description box for new dishes. If none is printed, it stays empty: nothing is written for you. Descriptions are shown to guests on the table QR menu and the restaurant's own order page. A dish already on your menu only gets its price updated, so its description is never changed by a photo.

## When the reader fails

A failed read now ends with a short reason in brackets, for example `(Reason: 404 NOT_FOUND)`, `(Reason: timed out)` or `(Reason: no connection …)`. It never contains the key or the provider's own message. The server log has the matching line (`AI provider … answered …`).
