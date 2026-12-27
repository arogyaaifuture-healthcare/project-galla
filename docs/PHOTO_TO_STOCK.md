# Photo to stock

Stock → Import → **Photo to stock**. Choose a stock list or a purchase bill as pictures (up to 10 pages) or a PDF.

- Uses the same AI settings as Photo to menu (`GALLA_AI_MENU_*` if set, otherwise the main `GALLA_AI_*`). No new settings.
- The reader copies name, quantity, unit and, only when the paper shows it, the price per unit. It never guesses a missing quantity or price; a line with no quantity is left out. A line whose unit is missing or unknown is marked **Check** and cannot be saved until a unit is chosen.
- Every line is reviewed before anything is saved.
  - A name you do not have becomes a new stock item (kind RAW, counted in g, ml or pcs; a pack unit such as crate or box counts 1 pack as 1 pcs, which can be edited later) with its stock set as opening stock.
  - A name you already have gets the quantity added. If it has no stock history, this is its opening stock; otherwise it is a stock adjustment ("Found more stock", note "Added from a stock paper").
  - A unit that does not fit the item, an item that is switched off or not tracked, or a name shared by several items is left alone.
- If the paper shows no price, the cost stays ₹0 until a purchase is recorded. For purchases with a supplier and bill, use the Buying tab.
- Limit: the same hourly limit as Photo to menu (`galla.ai.max-menu-photos-per-hour`, default 15 per restaurant).
- On the free Gemini tier, Google may use what is sent to improve its products: do not use it for papers you want kept private.
