# Dish pictures

- Owners and managers add, change or remove one picture per dish on the Menu page ("Add picture"). The app shrinks the chosen photo to at most 640 px (JPEG) before sending, so each stays well under the 400 KB limit. JPEG, PNG and WebP are accepted by the server and checked by their first bytes.
- Pictures are stored in the database (`menu_item_photos`, migration V039). No file storage, no keys. Cost: about 50 to 100 KB per dish in the database and its backups.
- Staff API: `PUT` / `DELETE /api/v1/menu/items/{id}/photo` (OWNER, MANAGER, active subscription), `GET /api/v1/menu/photos?outletId`. Public: `GET /api/v1/public/menu-photos/{dishId}` (cached for a day; the link carries `?v=` so a new picture shows at once). The dish id is not guessable and the picture is already on the public menu.
- The restaurant's own ordering page and the table QR menu now show each dish as a card: picture (your own, else the built-in food photo, else an icon), a green/red/amber veg mark, name, price and Add.
- Honest limits: one picture per dish (not per size); pictures are not copied by "Central menu publish"; the Kitchen and POS screens still show the built-in photos; no cropping tool (the whole photo is shrunk).
