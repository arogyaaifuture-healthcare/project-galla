# Rider location and live tracking

## Fixed in this change
- A rider with two live deliveries sent two location posts a moment apart; the server allowed one post per rider every 3 seconds, so the second was refused and the error was hidden. The limit is now per delivery.
- The rider page now shows what happened: "Last sent", "GPS signal is weak" (position not saved) or the server's message. Before, every failure was silent.
- The position time sent is clamped so a cached GPS fix is not dropped as too old.
- The browser permission header was already corrected in #130.

## New for the customer
The tracking page shows a small road: kitchen, a bike that moves as the rider's position updates, and the customer's door. Progress is measured against the farthest distance seen on that page, so it is approximate and starts again if the page is reopened. The page refreshes every 15 seconds while open.

## Limits (honest)
- A web page cannot send the rider's position once it is closed or the phone is locked. The rider must keep the Rider page open. Sharing in the background needs a native app.
- Place names along the way and a real route line need a map service with a key held on the server; not built.
