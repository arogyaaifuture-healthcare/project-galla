/**
 * Everything the home page and its pop-ups say, in one place. Edit this file to change the words, add a video or add a real review:
 *  - FEATURES: add a `video` (a .mp4/.webm path such as '/videos/billing.mp4', or a YouTube link) and the pop-up shows a player.
 *  - REVIEWS: the reviews below are SAMPLES (each is marked `sample: true` and shows a "Sample review" tag) so the design can be seen. Replace them with real reviews (with the customer's permission, optionally a `video`); real ones carry no tag.
 *  - PLANS: add plan cards when prices are final. With none, the Pricing pop-up tells visitors to call for current plans.
 *  - DEMO_VIDEOS: the "Watch Demo" videos in /public/demo (Hindi and English). The pop-up picks the language from the visitor's place or browser, and the visitor can switch.
 */
export type Feature = {
  id: string; icon: string; art?: string; title: string; tagline: string; text: string
  how: string[]; points: string[]; soon?: string; video?: string
}
export type Review = { name: string; role: string; quote: string; stars?: number; photo?: string; video?: string; sample?: boolean }
export type Plan = { name: string; price: string; period: string; points: string[]; highlight?: boolean }

export type DemoLang = 'hi' | 'en'
export const DEMO_VIDEOS: Record<DemoLang, { src: string; poster: string; label: string; title: string }> = {
  hi: { src: '/demo/galla-demo-hi.mp4', poster: '/demo/galla-demo-hi.jpg', label: 'हिंदी', title: 'गल्ला डेमो (हिंदी)' },
  en: { src: '/demo/galla-demo-en.mp4', poster: '/demo/galla-demo-en.jpg', label: 'English', title: 'Galla demo (English)' },
}
export const REVIEWS: Review[] = [
  { name: 'Aarav Mehta', role: 'Owner, sample cafe', quote: 'Orders reach the kitchen the moment we tap them. Our counter finally feels calm even at the lunch rush.', stars: 5, sample: true },
  { name: 'Priya Nair', role: 'Manager, sample family restaurant', quote: 'Splitting a table bill used to take minutes. Now it is a few taps and the guest pays by UPI right there.', stars: 5, sample: true },
  { name: 'Rohan Kapoor', role: 'Owner, sample quick-service outlet', quote: 'The day-end report tells me what sold and what is cash, so closing the shop takes minutes, not an hour.', stars: 5, sample: true },
  { name: 'Sneha Iyer', role: 'Owner, sample bakery', quote: 'Stock alerts saved us twice this month. We reorder before the shelf is empty.', stars: 4, sample: true },
  { name: 'Imran Qureshi', role: 'Partner, sample biryani house', quote: 'Our staff learned it in one shift. The kitchen board means no more shouting orders across the room.', stars: 5, sample: true },
  { name: 'Kavita Rao', role: 'Owner, sample tiffin kitchen', quote: 'Guests get a clean bill on WhatsApp and I get a clear record. Simple, and it just works.', stars: 5, sample: true },
]
export const PLANS: Plan[] = []

export const STEPS = [
  { id: 'billing', image: '/landing/step-order.jpg', title: 'Take Order', text: 'Quick and easy ordering from any device.', long: 'Pick the table, takeaway or delivery, tap the items, sizes and add-ons, and send. It works the same on a phone, a tablet and the counter computer.' },
  { id: 'kitchen', image: '/landing/step-kitchen.jpg', title: 'Kitchen Sync', text: 'Orders reach the kitchen instantly.', long: 'Each ticket lands on the right station the moment it is sent. Cooks mark items preparing and ready, and the floor sees it at once.' },
  { id: 'gst', image: '/landing/step-bill.jpg', title: 'Billing', text: 'Generate bills in seconds.', long: 'GST, discounts, packaging charge and split bills are worked out for you. Print the bill or send it to the guest’s phone.' },
  { id: 'upi', image: '/landing/step-payment.jpg', title: 'Payments', text: 'Accept multiple payment options.', long: 'Show a UPI QR with the amount filled in, or take cash. Several payment types can share one bill, and everything is reconciled at day close.' },
] as const

export const START = [
  { icon: '📝', title: 'Create your account', text: 'Tell us the restaurant name and your email. It takes a minute.' },
  { icon: '✅', title: 'We approve it', text: 'We look at every new restaurant personally and email you as soon as it is ready.' },
  { icon: '🚀', title: 'Start billing', text: 'Add your menu and tables, then take your first order. The first 30 days are free.' },
] as const

export const FEATURES: Feature[] = [
  { id: 'billing', icon: '⚡', title: 'Fast billing', tagline: 'Dine-in, takeaway and delivery on one screen.', text: 'Built for a busy counter: choose the table or order type, tap items, send to the kitchen and bill in a few taps.',
    how: ['Choose a table, takeaway or delivery.', 'Tap items, sizes and add-ons.', 'Send it to the kitchen.', 'Take payment, then print or share the bill.'], points: ['Split bills', 'Credit notes and refunds', 'Open items and combos', 'Packaging charge'] },
  { id: 'tables', icon: '🪑', art: '/landing/ov-tables.png', title: 'Tables & KOT', tagline: 'A live floor view with kitchen tickets.', text: 'See every table at a glance, open orders from the floor and move guests around without re-entering anything.',
    how: ['Open the floor view.', 'Tap a table to start or continue its order.', 'Send: the kitchen ticket goes to the right station.', 'Transfer or merge tables when guests move.'], points: ['Live table status', 'Transfer and merge', 'Reservations', 'Table QR for guests'] },
  { id: 'kitchen', icon: '👨‍🍳', title: 'Kitchen board', tagline: 'Tickets by station, status by item.', text: 'The kitchen sees what to cook, in order, and the floor sees what is ready for pickup.',
    how: ['A ticket appears on its station the moment it is sent.', 'Cooks mark items preparing, then ready.', 'The floor is told what is ready for pickup.', 'The expo board shows everything leaving the pass.'], points: ['Kitchen, bar or any station', 'Token display for counters', 'Expo view', 'Ticket printing with the print agent'] },
  { id: 'gst', icon: '🇮🇳', title: 'GST done right', tagline: 'Tax and invoices without the arithmetic.', text: 'Set your tax once. Every bill carries the right CGST and SGST and a clean invoice number.',
    how: ['Set up your tax profile once.', 'Galla applies it to every item.', 'Bills show the tax split and a running invoice number.', 'Reports total it up for your accountant.'], points: ['CGST and SGST', 'Invoice numbering', 'Tax in reports', 'Tax totals by day'] },
  { id: 'upi', icon: '📲', title: 'UPI QR payments', tagline: 'Show a QR, get paid, reconcile.', text: 'Your own UPI ID, with the bill amount filled in. The money goes straight into your account.',
    how: ['Add your UPI ID once in Settings.', 'Finish the bill.', 'Show the QR with the amount filled in.', 'Mark it paid; it is counted in your day close.'], points: ['Cash, UPI and split payments', 'Shifts and cash drawer', 'Blind count at close', 'Cash in and out'] },
  { id: 'print', icon: '🖨️', art: undefined, title: 'Bills & KOT printing', tagline: 'Paper when you want it.', text: 'Print bills and kitchen tickets from the browser, or use the optional print agent for thermal printers.',
    how: ['Pick your printer in Settings.', 'Bills and tickets print on send or on request.', 'A reprint is clearly marked DUPLICATE.', 'The print agent keeps printing even without internet.'], points: ['Thermal printers', 'Kitchen tickets', 'Duplicate marking', 'Optional print agent'] },
  { id: 'menu', icon: '🍽️', art: '/landing/ov-menu.png', title: 'Menu management', tagline: 'Your menu, your way.', text: 'Categories, sizes, add-ons and combos, with menus that show only at the hours you choose.',
    how: ['Start from a ready-made menu or add your own.', 'Add sizes, add-ons and combos.', 'Choose when each part is served, such as breakfast or dinner.', 'Publish one menu to several outlets.'], points: ['Variants and add-ons', 'Breakfast, lunch and dinner menus', 'Central menu for outlets', 'Starter menus'] },
  { id: 'offers', icon: '🏷️', art: '/landing/ov-offers.png', title: 'Discounts & offers', tagline: 'Offers that switch on by themselves.', text: 'Happy hour, lunch prices, table-wise prices and coupons, with clear limits so nothing is abused.',
    how: ['Create a price rule or a coupon.', 'Choose the hours, tables or items it covers.', 'Galla applies it at the right time.', 'See what each offer cost you in reports.'], points: ['Happy hour', 'Coupons with limits', 'Table-wise prices', 'Clear refusal reasons'] },
  { id: 'reports', icon: '📊', art: '/landing/ov-reports.png', title: 'Reports & day close', tagline: 'Know how the day went.', text: 'Daily sales, payments, items and cashier collections, then close the day and get the summary by email.',
    how: ['Open Reports and pick a day.', 'See sales, payments, items and collections.', 'Download a CSV for your accountant.', 'Close the day; the summary email goes out.'], points: ['Sales and payments', 'Item-wise sales', 'CSV download', 'Day-close email'] },
  { id: 'staff', icon: '👥', art: '/landing/ov-staff.png', title: 'Staff roles', tagline: 'The right access for each person.', text: 'Owner, manager, cashier, captain and more. Everyone sees what they need, and every action is recorded.',
    how: ['Add a staff member and pick their role.', 'They sign in and see only their screens.', 'Sensitive actions need the right role.', 'The activity log shows who did what.'], points: ['Role-based access', 'Activity log', 'Cashier-wise collections', 'Disable a person instantly'] },
  { id: 'stock', icon: '📦', art: '/landing/ov-inventory.png', title: 'Inventory', tagline: 'Know what is running low before the rush finds out.', text: 'Recipes take stock off automatically when a bill is paid. Buy, count, transfer and see your food cost.',
    how: ['Add stock items, or import them from a spreadsheet.', 'Write a recipe for each dish.', 'Stock comes off as bills are paid.', 'Get a low-stock email and see food cost for every dish.'], points: ['Purchases and vendors', 'Stock counts', 'Transfers between outlets', 'Food cost per dish'] },
  { id: 'online', icon: '🛵', art: '/landing/ov-online.png', title: 'Online orders', tagline: 'One inbox for every order that is not at a table.', text: 'Take delivery and pickup orders in one place, assign riders and give guests a link to follow their order.',
    how: ['An order arrives in the online orders inbox.', 'It goes to the kitchen like any other order.', 'Assign a rider; riders sign in to see their deliveries.', 'The guest follows it on a tracking link.'], points: ['Delivery and pickup', 'Rider accounts', 'Live tracking link'], soon: 'A direct Zomato and Swiggy connection is on the way.' },
  { id: 'offline', icon: '📶', title: 'Works offline', tagline: 'Keep billing when the internet drops.', text: 'Pair a counter once, and it keeps taking orders and bills without internet, then sends everything when the connection returns.',
    how: ['Pair the counter in Terminals.', 'Install Galla on it like an app.', 'If the internet drops, keep taking orders and bills.', 'When it returns, everything syncs on its own.'], points: ['Installs like an app', 'Bill numbers never repeat', 'Prints without internet via the agent'], soon: 'Offline billing is switched on per counter. We set it up with you and test it on your own counter first.' },
  { id: 'guests', icon: '🧑‍🤝‍🧑', title: 'Guests & loyalty', tagline: 'Know your regulars.', text: 'Keep a customer book, reward regulars and run credit accounts for those who pay later.',
    how: ['Add a guest when you take an order.', 'Their visits and spend build up on their own.', 'Reward them with points or keep an account.', 'Hold a table for them with a reservation.'], points: ['Customer book', 'Loyalty points', 'On-account billing', 'Reservations'] },
  { id: 'whatsapp', icon: '💬', title: 'WhatsApp bills', tagline: 'The bill on the guest’s phone.', text: 'Send the bill link to the guest on WhatsApp, with their consent, so there is no paper to lose.',
    how: ['Finish the bill.', 'Tap share and pick WhatsApp.', 'The guest opens a clean bill page.', 'They can pay or keep it for their records.'], points: ['Bill link for guests', 'Works with any phone'], soon: 'Taking orders on WhatsApp is on the way.' },
]

export const OVERVIEW: [string, string, string][] = [
  ['menu', 'Menu Management', '/landing/ov-menu.png'], ['tables', 'Table & KOT', '/landing/ov-tables.png'], ['staff', 'Staff Management', '/landing/ov-staff.png'], ['reports', 'Reports & Analytics', '/landing/ov-reports.png'],
  ['online', 'Online Orders', '/landing/ov-online.png'], ['stock', 'Inventory', '/landing/ov-inventory.png'], ['offers', 'Discounts & Offers', '/landing/ov-offers.png'], ['more', 'And Much More...', '/landing/ov-more.png'],
]

/** Which sound and hover animation each step / overview tile uses. */
export const STEP_CUE: Record<string, string> = { billing: 'order', kitchen: 'kitchen', gst: 'bill', upi: 'pay' }
