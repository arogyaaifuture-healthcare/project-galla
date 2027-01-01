// End-to-end check of the real stack: browser -> frontend -> API -> PostgreSQL.
import { chromium } from 'playwright'
import { execFileSync } from 'node:child_process'
import { createHmac } from 'node:crypto'
import { mkdirSync, readFileSync } from 'node:fs'
const BASE = process.env.E2E_BASE ?? 'http://localhost:4173'
const stamp = Date.now(); const email = `owner${stamp}@e2e.test`; const PW = 'correct-horse-battery-1'
const sql = (q) => execFileSync('psql', [process.env.E2E_DB_URL, '-Atc', q], { encoding: 'utf8' })
mkdirSync('shots', { recursive: true })
const browser = await chromium.launch()
const errors = []
const watch = (page, who) => {
  page.on('pageerror', (e) => errors.push(`${who}: ${e}`))
  page.on('console', (m) => { if (m.type() === 'error' && !/status of (401|402|403|422)/.test(m.text())) errors.push(`${who}: ${m.text()}`) })
}
const B32 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'
const totp = (secret, stepNo) => { // RFC 6238, independent of the backend implementation
  let bits = ''; for (const c of secret) bits += B32.indexOf(c).toString(2).padStart(5, '0')
  const key = Buffer.from(Array.from({ length: Math.floor(bits.length / 8) }, (_, i) => parseInt(bits.slice(i * 8, i * 8 + 8), 2)))
  const msg = Buffer.alloc(8); msg.writeBigUInt64BE(BigInt(stepNo)); const h = createHmac('sha1', key).update(msg).digest(); const o = h[19] & 15
  return String((((h[o] & 0x7f) << 24) | (h[o + 1] << 16) | (h[o + 2] << 8) | h[o + 3]) % 1000000).padStart(6, '0')
}
const nowStep = () => Math.floor(Date.now() / 30000)
const step = (n) => console.log('✔', n)
// The API runs without a mail server, so it prints each email (with E2E's GALLA_MAIL_LOG_BODY) into its log; the sign-in code is read from there.
const API_LOG = process.env.E2E_API_LOG ?? '../api.log'
const codesFor = (to) => [...readFileSync(API_LOG, 'utf8').matchAll(new RegExp(`to=${to.replaceAll('.', '\\.')} subject=Your Galla sign-in code[\\s\\S]*?code is (\\d{6})`, 'g'))].map((m) => m[1])
const waitForNewCode = async (to, before) => { for (let i = 0; i < 40; i++) { const c = codesFor(to); if (c.length > before) return c.at(-1); await new Promise((r) => setTimeout(r, 250)) } throw new Error('no sign-in code email for ' + to) }
const platformEmail = 'root@galla.test'
/** Platform sign-in by emailed code; returns after the code step (the caller handles any app-code step). */
const platformCodeLogin = async (page) => {
  sql("update platform_login_codes set created_at = created_at - interval '2 minutes'")   // lift the one-code-per-minute limit between sign-ins
  const before = codesFor(platformEmail).length
  await page.getByRole('button', { name: /Platform sign-in/ }).click()
  await page.getByLabel('Email').fill(platformEmail); await page.getByRole('button', { name: 'Email me a code' }).click()
  const code = await waitForNewCode(platformEmail, before)
  await page.getByLabel('6-digit code from your email').fill('000000'); await page.getByRole('button', { name: 'Sign in', exact: true }).click(); await expectText(page, 'not correct or has expired')
  await page.getByLabel('6-digit code from your email').fill(code); await page.getByRole('button', { name: 'Sign in', exact: true }).click()
}
const expectText = async (page, text, t = 15000) => page.waitForFunction((needle) => document.body.innerText.includes(needle), text, { timeout: t })
// The side list ('Main') has every page as a button. In the top bar ('Primary') Tables and Online orders are buttons and every other page sits in the
// Orders, Menu or Settings menu, so those are reached by opening the menu first.
const MENU_OF = { Kitchen: 'Orders', 'Order history': 'Orders', Reports: 'Orders', 'Day close': 'Orders', 'Price rules': 'Menu', 'Menu tools': 'Menu', Setup: 'Settings', Staff: 'Settings', Settings: 'Settings', Subscription: 'Settings', Activity: 'Settings', Help: 'Settings' }
const shellNavButton = (page, nav, name) => {
  if (nav === 'Main' || !MENU_OF[name]) return page.getByRole('navigation', { name: nav === 'Workspace' ? 'Primary' : nav }).getByRole('button', { name, exact: true })
  const menu = MENU_OF[name]
  const opener = page.getByRole('navigation', { name: 'Primary' }).getByRole('button', { name: new RegExp('^' + menu) })
  const item = page.getByRole('menu', { name: menu }).getByRole('menuitem', { name, exact: true })
  return { click: async () => { await opener.click(); await item.click() }, waitFor: (o) => opener.waitFor(o) }
}
/** The sign-in form lives in a pop-up on the landing page: open it unless it is already open. */
const openSignIn = async (page) => {
  const form = page.getByLabel('Email')
  if (await form.first().isVisible().catch(() => false)) return
  await page.getByRole('button', { name: 'Sign in →' }).first().click()
}
const restaurantSignOut = async (page) => {
  await page.getByRole('button', { name: 'Profile and account information' }).click()
  await page.getByRole('button', { name: 'Sign out' }).click()
}

const owner = await browser.newPage({ viewport: { width: 1100, height: 800 } }); watch(owner, 'restaurant')
const admin = await (await browser.newContext({ viewport: { width: 1100, height: 800 } })).newPage(); watch(admin, 'platform')

// 1. register -> waits for the super admin -> approved -> trial
await owner.goto(BASE)
await owner.getByRole('button', { name: 'Get Started Free →' }).first().click()
await owner.getByLabel('Restaurant name').fill('Spice Hub'); await owner.getByLabel('Your name').fill('Asha')
await openSignIn(owner); await owner.getByLabel('Email').fill(email); await owner.getByLabel('Password', { exact: true }).fill(PW)
await owner.getByRole('button', { name: 'Create account' }).click()
await expectText(owner, 'Request received'); await expectText(owner, 'as soon as your account is approved')
step('a new restaurant waits for approval and is not signed in')
await owner.getByRole('button', { name: 'Back to sign in' }).click()
await openSignIn(owner); await owner.getByLabel('Email').fill(email); await owner.getByLabel('Password', { exact: true }).fill(PW); await owner.getByRole('button', { name: 'Sign in', exact: true }).click()
await expectText(owner, 'waiting for approval'); step('a pending restaurant cannot sign in')
if (Number(sql(`select count(*) from notification_outbox where template_code='REGISTRATION_ADMIN_ALERT' and payload->>'email'='${email}'`)) !== 1) errors.push('the super admin was not told about the new request')
await admin.goto(BASE); await openSignIn(admin); await platformCodeLogin(admin)
await admin.getByRole('button', { name: 'Overview' }).click(); await expectText(admin, 'waiting for your approval')
await admin.getByRole('button', { name: 'Restaurants' }).click()
await admin.getByRole('button', { name: 'Approve Spice Hub' }).click(); await admin.getByRole('button', { name: 'Approve and email them' }).click()
await admin.getByRole('button', { name: 'Approve Spice Hub' }).waitFor({ state: 'detached' })
if (Number(sql(`select count(*) from notification_outbox where template_code='REGISTRATION_APPROVED' and recipient='${email}'`)) !== 1) errors.push('the approval email was not queued')
await openSignIn(owner); await owner.getByLabel('Email').fill(email); await owner.getByLabel('Password', { exact: true }).fill(PW); await owner.getByRole('button', { name: 'Sign in', exact: true }).click()
await expectText(owner, 'Free trial: 30 days left'); step('after approval the restaurant signs in with a 30-day trial')

// 2. menu
await shellNavButton(owner, 'Main', 'Menu').click()
await owner.getByLabel('Category name').fill('Starters'); await owner.getByRole('button', { name: 'Add category' }).click()
const startersCategory = owner.getByRole('button', { name: /^Starters \d+$/ })
await startersCategory.waitFor({ state: 'visible' }); await startersCategory.click()
await owner.getByRole('heading', { name: 'Starters', exact: true }).waitFor({ state: 'visible' })
await owner.getByLabel('Category', { exact: true }).selectOption({ label: 'Starters' })
await owner.getByLabel('Item name').fill('Paneer Tikka'); await owner.getByLabel('Price').fill('120.50'); await owner.getByRole('button', { name: 'Add item' }).click()
await expectText(owner, '₹120.50'); await owner.screenshot({ path: 'shots/1-menu.png' }); step('menu category and item added')

// 3. activity log shows what happened
await shellNavButton(owner, 'Workspace', 'Activity').click(); await expectText(owner, 'Menu item created'); step('activity log records actions')

// 4. super admin sets UPI id and price
await admin.getByRole('button', { name: 'Settings' }).click()
await admin.getByLabel(/Your UPI ID/).fill('galla@okbank'); await admin.getByLabel(/Name shown in the UPI app/).fill('Galla Tech'); await admin.getByRole('button', { name: 'Save' }).click(); await expectText(admin, 'Saved.')
await admin.getByRole('button', { name: 'Plans' }).click()
const plan = admin.locator('form').first(); await plan.getByLabel(/Monthly/).fill('500'); await plan.getByLabel(/Quarterly/).fill('1400'); await plan.getByLabel(/Yearly/).fill('5000'); await plan.getByRole('button', { name: 'Save' }).click(); await expectText(admin, 'Standard saved.')
step('super admin sets UPI id and prices')

// 5. trial ends -> restaurant is locked until it pays
sql(`update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id = (select tenant_id from users where email='${email}')`)
await restaurantSignOut(owner)
await openSignIn(owner); await owner.getByLabel('Email').fill(email); await owner.getByLabel('Password', { exact: true }).fill(PW); await owner.getByRole('button', { name: 'Sign in', exact: true }).click()
await expectText(owner, 'Subscription ended'); step('after the trial the restaurant is locked')

// 6. restaurant pays by UPI QR
await owner.getByRole('radio', { name: /Quarterly/ }).waitFor(); await owner.getByRole('button', { name: 'Pay now' }).click()
await owner.getByAltText('UPI payment QR code').waitFor(); await expectText(owner, '₹500.00')
const subscriptionQr = async (amount) => {
  await owner.waitForFunction((expected) => {
    const link = document.querySelector('a[href^="upi://pay"]')
    if (!link) return false
    const params = new URL(link.href).searchParams
    return params.get('pa') === 'galla@okbank' && params.get('am') === expected
  }, amount)
  await owner.getByAltText('UPI payment QR code').waitFor()
  return owner.getByAltText('UPI payment QR code').getAttribute('src')
}
let previousQr = await subscriptionQr('500.00')
await owner.getByRole('radio', { name: /Quarterly/ }).click()
await expectText(owner, 'This QR is for the current invoice')
owner.once('dialog', (d) => d.dismiss())
await owner.getByRole('button', { name: 'Replace invoice' }).click()
if ((await subscriptionQr('500.00')) !== previousQr) throw new Error('Dismissing replacement changed the existing subscription QR')
for (const [period, amount] of [['Quarterly', '1400.00'], ['Yearly', '5000.00'], ['Monthly', '500.00']]) {
  await owner.getByRole('radio', { name: new RegExp(period) }).click()
  owner.once('dialog', (d) => d.accept())
  await owner.getByRole('button', { name: 'Replace invoice' }).click()
  const nextQr = await subscriptionQr(amount)
  if (!nextQr || nextQr === previousQr) throw new Error(`Subscription QR did not change for ${period}`)
  previousQr = nextQr
}
step('subscription QR follows confirmed billing-period changes and uses the platform UPI account')
await owner.screenshot({ path: 'shots/2-pay.png' })
await owner.getByLabel(/UTR/).fill('412345678901'); await owner.getByRole('button', { name: 'I have paid' }).click(); await expectText(owner, 'received'); step('restaurant sees the QR and submits the UTR')

// 7. super admin confirms
admin.on('dialog', (d) => d.accept())
await admin.getByRole('button', { name: 'Settings' }).click(); await admin.getByRole('button', { name: 'Payments' }).click()
await expectText(admin, 'Spice Hub'); await admin.screenshot({ path: 'shots/3-admin.png' })
await admin.getByRole('button', { name: 'Confirm' }).click(); await expectText(admin, 'No payments waiting.'); step('super admin confirms the payment')

// 8. access is back
await restaurantSignOut(owner)
await openSignIn(owner); await owner.getByLabel('Email').fill(email); await owner.getByLabel('Password', { exact: true }).fill(PW); await owner.getByRole('button', { name: 'Sign in', exact: true }).click()
await shellNavButton(owner, 'Main', 'Menu').click()
await expectText(owner, 'Paneer Tikka'); step('access restored after payment')

// 8b. a reload keeps the owner signed in (refresh cookie), staff can be added, and a disabled cashier loses access at once
await owner.reload(); await shellNavButton(owner, 'Main', 'Menu').click()
await expectText(owner, 'Paneer Tikka'); step('reload restores the session from the refresh cookie')

// 8c. point of sale: set up tax, station, table, then run a dine-in order and count the clicks
await shellNavButton(owner, 'Primary', 'Setup').click()
await expectText(owner, 'Billing settings', 8000).catch(() => {})
const setupTab = (name) => owner.getByRole('tab', { name: new RegExp('^' + name) }).click()
await setupTab('Tax')
const taxForm = owner.getByRole('form', { name: 'Add tax profile' })
await taxForm.getByLabel('Name', { exact: true }).fill('GST 5%'); await taxForm.getByRole('button', { name: 'Save profile' }).click(); await expectText(owner, '2.5% ')
await setupTab('Kitchen stations')
await owner.getByRole('form', { name: 'Add station' }).getByLabel('Station name').fill('Tandoor'); await owner.getByRole('form', { name: 'Add station' }).getByRole('button', { name: 'Add station' }).click(); await owner.getByRole('button', { name: 'Turn off Tandoor' }).waitFor()
await setupTab('Floor')
await owner.getByRole('form', { name: 'Add area' }).getByLabel('Area name').fill('Hall'); await owner.getByRole('form', { name: 'Add area' }).getByRole('button', { name: 'Add area' }).click()
await owner.getByRole('form', { name: 'Add table' }).getByLabel('Table name').fill('T1'); await owner.getByRole('form', { name: 'Add table' }).getByRole('button', { name: 'Add table' }).click(); await owner.getByRole('button', { name: 'Turn off T1 in Hall' }).waitFor()
await setupTab('Billing')
await owner.getByLabel('Cashier may discount up to %').fill('5'); await owner.getByRole('button', { name: 'Save billing settings' }).click(); await expectText(owner, 'Billing settings saved')
step('owner sets up tax, kitchen station, area, table and billing settings')
await shellNavButton(owner, 'Primary', 'Menu tools').click()
await owner.getByRole('searchbox', { name: 'Search item settings' }).fill('Paneer Tikka')   // the item list is paginated, so find the item first
const assigned = async (action) => { await Promise.all([owner.waitForResponse((r) => r.url().includes('/assignment') && r.ok()), action]); await owner.waitForResponse((r) => r.url().includes('/catalog/pos') && r.ok()) }
await assigned(owner.getByLabel('Tax for Paneer Tikka').selectOption({ label: 'GST 5%' }))
await assigned(owner.getByLabel('Station for Paneer Tikka').selectOption({ label: 'Tandoor' }))
await owner.getByLabel('CSV file').setInputFiles({ name: 'menu.csv', mimeType: 'text/csv', buffer: Buffer.from('category,name,price,tax_profile\nDrinks,Masala Chai,30,GST 5%\nDrinks,Cold Coffee,abc,\n') })
await owner.getByRole('button', { name: 'Import', exact: true }).click(); await expectText(owner, 'Nothing was imported'); await expectText(owner, 'Row 3: Price must be')
await owner.getByLabel('…or paste it here').fill('category,name,price,tax_profile\nDrinks,Masala Chai,30,GST 5%\n'); await owner.getByRole('button', { name: 'Import', exact: true }).click(); await expectText(owner, 'Imported 1 items')
step('tax and station assigned to an item; CSV import rejects a bad file whole and imports a good one')
await shellNavButton(owner, 'Main', 'Settings').click(); await owner.getByLabel(/New PIN/).fill('4821'); await owner.getByRole('button', { name: 'Save PIN' }).click(); await expectText(owner, 'Approval PIN saved.')
let clicks = 0; const click = async (l) => { clicks++; await l.click() }
await click(shellNavButton(owner, 'Primary', 'Tables'))
await click(owner.getByRole('button', { name: /Table T1, Free/ }))
await click(owner.getByRole('button', { name: /Paneer Tikka/ }).first())
await click(owner.getByRole('button', { name: /Send to kitchen/ })); await expectText(owner, 'KOT 1')
await click(owner.getByRole('button', { name: 'Proceed to Pay' }))
await expectText(owner, '₹127.00'); await expectText(owner, 'Still to pay')
await owner.getByLabel('Cash given').fill('200'); await expectText(owner, '₹73.00')
await click(owner.getByRole('button', { name: 'Record payment' })); await expectText(owner, 'Paid in full')
await owner.screenshot({ path: 'shots/5-pos-paid.png' })
await click(owner.getByRole('button', { name: 'Done' })); await click(owner.getByRole('button', { name: '← Tables' }))
await owner.getByRole('button', { name: /Table T1, Free/ }).waitFor()
if (clicks > 12) errors.push(`pos: a dine-in order took ${clicks} clicks (limit 12)`)
step(`dine-in order from table to paid bill in ${clicks} clicks, table is free again`)
owner.on('dialog', async (d) => { await d.accept('Entered the wrong table') })      // cancelling an order still asks for a reason in a browser box
await click(owner.getByRole('button', { name: /Table T1, Free/ })); await click(owner.getByRole('button', { name: /Paneer Tikka/ }).first())
await owner.getByRole('button', { name: 'Proceed to Pay' }).click(); await owner.getByRole('button', { name: 'UPI', exact: true }).click(); await owner.getByRole('button', { name: 'Continue with UPI' }).click(); await expectText(owner, 'B-')
await owner.getByRole('button', { name: 'Void bill' }).click(); await owner.getByLabel(/Why is this bill being voided/).fill('Entered the wrong table'); await owner.getByRole('button', { name: 'Void this bill' }).click(); await expectText(owner, 'Still to pay')
await owner.getByRole('button', { name: 'Back', exact: true }).click(); await owner.getByRole('button', { name: 'Proceed to Pay' }).click(); await expectText(owner, 'Still to pay')
step('a bill can be voided by the owner with a reason and the order is billable again')
await owner.getByRole('button', { name: 'Back', exact: true }).click()
await owner.getByRole('button', { name: 'Cancel order' }).click(); await owner.getByRole('button', { name: /Table T1, Free/ }).waitFor(); step('an unsent order can be cancelled and frees the table')

// 8c3. phase-1 scenarios 1-7, 9, 13 and 14 against the real API (a second tenant is used for the cross-tenant check)
const call = (token) => async (method, path, body, headers = {}) => {
  const idem = /\/(kots|bills|payments|void|close|upi-qr|confirm)$/.test(path) ? { 'Idempotency-Key': crypto.randomUUID() } : {}
  const r = await fetch(`${BASE}/api/v1${path}`, { method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}), ...idem, ...headers }, body: body ? JSON.stringify(body) : undefined })
  let j = null; try { j = await r.json() } catch { /* empty body */ }
  return { s: r.status, j }
}
const must = (cond, msg) => { if (!cond) throw new Error(`api scenario: ${msg}`) }
const login = async (mail, pw, role) => { const r = await call()('POST', '/auth/login', { email: mail, password: pw, ...(role ? { role } : {}) }); return r }
const ownerLogin = await login(email, PW); must(ownerLogin.s === 200, `owner login ${ownerLogin.s}`)
const O = call(ownerLogin.j.accessToken)
const outletId = (await O('GET', '/outlets')).j[0].id
const items = (await O('GET', `/menu/items?outletId=${outletId}`)).j
const tikka = items.find((i) => i.name === 'Paneer Tikka').id, chai = items.find((i) => i.name === 'Masala Chai').id
const area = (await O('GET', `/floor/areas?outletId=${outletId}`)).j[0].id
const mkTable = async (name) => (await O('POST', '/floor/tables', { outletId, areaId: area, name, capacity: 4 })).j.id
const [t2, t3, t4] = [await mkTable('T2'), await mkTable('T3'), await mkTable('T4')]
const mk = async (api, tableId, ...ids) => {
  const o = await api('POST', '/orders', tableId ? { outletId, orderType: 'DINE_IN', tableId } : { outletId, orderType: 'TAKEAWAY' }); must(o.s === 201, `create order ${o.s}`)
  const order = o.j.order?.id ?? o.j.id
  const lines = []
  for (const id of ids) { const a = await api('POST', `/orders/${order}/items`, { menuItemId: id, quantity: '1' }); must(a.s === 201, `add item ${a.s}`); lines.push(a.j.id ?? a.j.items.at(-1).id) }
  return { order, lines }
}
const detail = async (api, order) => (await api('GET', `/orders/${order}`)).j
const lineIds = async (api, order) => (await detail(api, order)).items.filter((i) => i.status === 'ACTIVE').map((i) => i.id)
const bill = async (api, order, body = {}) => api('POST', `/orders/${order}/bills`, body)
const pay = (api, id, amount, method = 'CASH', tendered) => api('POST', `/bills/${id}/payments`, { method, amount, ...(method === 'CARD' ? { reference: 'TXN-1' } : {}), ...(tendered ? { tenderedAmount: tendered } : {}) })
const payFull = (api, b, tendered = '500.00') => pay(api, b.j.id, b.j.grandTotal, 'CASH', tendered)
await O('PUT', '/users/me/pin', { pin: '4821' })
const staffIn = async (role) => { const m = `api-${role.toLowerCase()}${stamp}@e2e.test`; const r = await O('POST', '/users', { name: `E2E ${role}`, email: m, role, password: 'staff-pass-1234' }); must(r.s === 201, `create ${role} ${r.s}`); const l = await login(m, 'staff-pass-1234'); must(l.s === 200, `${role} login ${l.s}`); return { api: call(l.j.accessToken), mail: m } }
const C = (await staffIn('CASHIER')).api; const M = (await staffIn('MANAGER')).api
await M('PUT', '/users/me/pin', { pin: '9753' })

// 1. login: invalid, locked, role restrictions
const lockMail = (await staffIn('CAPTAIN')).mail
must((await login(lockMail, 'wrong-password-1')).s === 401, 'invalid login is 401')
for (let i = 0; i < 5; i++) await login(lockMail, 'wrong-password-1')
must((await login(lockMail, 'staff-pass-1234')).s === 423, 'the account locks after repeated failures')
must((await C('GET', '/users')).s === 403, 'a cashier cannot list staff')
must((await call()('GET', `/orders?outletId=${outletId}`)).s === 401, 'no token is 401')
step('scenario 1: invalid login 401, locked account 423, role-restricted and unauthenticated calls refused')

// 2. two KOTs on one table, then bill, cash with change, paid
const o2 = await mk(O, t2, tikka)
must((await O('POST', `/orders/${o2.order}/kots`)).s === 201, 'first KOT')
must((await O('POST', `/orders/${o2.order}/items`, { menuItemId: chai, quantity: '2' })).s === 201, 'second round')
const k2 = await O('POST', `/orders/${o2.order}/kots`); must(k2.s === 201, 'second KOT')
must((await detail(O, o2.order)).kots.length >= 2, 'two KOTs exist')
const b2 = await bill(O, o2.order); must(b2.s === 201, `bill ${b2.s}`)
const p2 = await payFull(O, b2); must(p2.s === 201 && p2.j.status === 'PAID' && p2.j.changeAmount !== '0.00', `cash with change ${p2.s} ${JSON.stringify(p2.j)}`)
must((await detail(O, o2.order)).order.status === 'PAID', 'order is paid')
step('scenario 2: two KOTs, bill, cash payment with change, order paid')

// 3. discount above the cashier limit needs a manager PIN; a wrong PIN is refused
const o3 = await mk(C, null, tikka)
const d = { discountType: 'PERCENT', discountValue: '20', discountReason: 'Regular guest' }
const noTok = await bill(C, o3.order, d); must(noTok.s === 403 && noTok.j.code === 'OVERRIDE_REQUIRED', `discount needs approval ${noTok.s}`)
must((await C('POST', '/auth/override', { outletId, pin: '1111' })).s >= 400, 'wrong PIN refused')
const tok = await C('POST', '/auth/override', { outletId, pin: '9753' }); must(tok.s === 200 && tok.j.overrideToken, `override ${tok.s}`)
const withTok = await bill(C, o3.order, d); must(withTok.s === 403, 'a token is required in the header, not remembered')
const okBill = await C('POST', `/orders/${o3.order}/bills`, d, { 'X-Override-Token': tok.j.overrideToken }); must(okBill.s === 201, `approved discount ${okBill.s} ${JSON.stringify(okBill.j)}`)
await payFull(C, okBill)
step('scenario 3: discount above the cashier limit needs a manager PIN; wrong PIN refused')

// 4. cancelling a sent line needs approval and a reason; the audit log records it
const o4 = await mk(C, null, tikka, chai); await C('POST', `/orders/${o4.order}/kots`)
const line = (await lineIds(C, o4.order))[0]
must((await C('POST', `/orders/${o4.order}/items/${line}/cancel`, { reason: 'Guest changed mind' })).s === 403, 'cancel after KOT needs approval')
const tok4 = await C('POST', '/auth/override', { outletId, pin: '4821' })
const c4 = await C('POST', `/orders/${o4.order}/items/${line}/cancel`, { reason: 'Guest changed mind' }, { 'X-Override-Token': tok4.j.overrideToken }); must(c4.s === 200, `approved cancel ${c4.s}`)
must(Number(sql(`select count(*) from audit_logs where action='ORDER_ITEM_CANCELLED' and entity_id='${o4.order}'`)) === 1, 'cancel is in the audit log')
step('scenario 4: cancel after KOT needs approval and a reason, and is audited')

// 5. split by items: two bills, both paid, order paid
const o5 = await mk(O, null, tikka, chai); const [l1, l2] = await lineIds(O, o5.order)
const s1 = await bill(O, o5.order, { orderItemIds: [l1] }), s2 = await bill(O, o5.order, { orderItemIds: [l2] }); must(s1.s === 201 && s2.s === 201, 'two bills')
must((await detail(O, o5.order)).order.status === 'BILLED', 'billed while one is unpaid')
await payFull(O, s1); must((await detail(O, o5.order)).order.status === 'BILLED', 'still billed with one bill unpaid')
await payFull(O, s2); must((await detail(O, o5.order)).order.status === 'PAID', 'paid when both are')
step('scenario 5: split by items gives two bills; the order is paid when both are')

// 6. equal split: three payments, a fourth is rejected
const o6 = await mk(O, null, tikka); const b6 = await bill(O, o6.order); const total = Number(b6.j.grandTotal)
const share = Math.floor((total * 100) / 3) / 100; const last = (total - share * 2).toFixed(2)
must((await pay(O, b6.j.id, share.toFixed(2))).s === 201 && (await pay(O, b6.j.id, share.toFixed(2))).s === 201, 'first two shares')
const p6 = await pay(O, b6.j.id, last, 'CARD'); must(p6.s === 201 && p6.j.status === 'PAID', 'third share pays in full')
must((await pay(O, b6.j.id, '1.00')).s >= 400, 'a fourth payment is rejected')
step('scenario 6: three payments settle the bill and a fourth is rejected')

// 7. void: cashier refused, manager can void unpaid, only the owner can void paid
const o7 = await mk(O, null, tikka); const b7 = await bill(O, o7.order)
must((await C('POST', `/bills/${b7.j.id}/void`, { reason: 'Cashier tries' })).s === 403, 'cashier cannot void')
must((await M('POST', `/bills/${b7.j.id}/void`, { reason: 'Wrong table billed' })).s === 200, 'manager voids an unpaid bill')
must((await detail(O, o7.order)).order.status === 'OPEN', 'the order is open again')
const b7b = await bill(O, o7.order); await payFull(O, b7b)
must((await M('POST', `/bills/${b7b.j.id}/void`, { reason: 'Manager on paid' })).s === 403, 'manager cannot void a paid bill')
must((await O('POST', `/bills/${b7b.j.id}/void`, { reason: 'Owner on paid' })).s === 200, 'owner voids a paid bill')
step('scenario 7: void rules hold for cashier, manager and owner')

// 9. table transfer and merge
const o9a = await mk(O, t3, tikka), o9b = await mk(O, t4, chai)
const tr = await O('POST', `/orders/${o9a.order}/transfer`, { tableId: await mkTable('T5') }); must(tr.s === 200, `transfer ${tr.s}`)
const mg = await O('POST', `/orders/${o9a.order}/merge`, { sourceOrderId: o9b.order }); must(mg.s === 200, `merge ${mg.s}`)
must((await lineIds(O, o9a.order)).length === 2, 'merged order has both lines')
must((await detail(O, o9b.order)).order.status === 'CANCELLED', 'the source order is closed')
step('scenario 9: table transfer and merge')

// 13. double-click on the submit buttons creates one record each
const o13 = await mk(O, t2, tikka)
await shellNavButton(owner, 'Primary', 'Tables').click(); await owner.getByRole('button', { name: /Table T2/ }).click()
await owner.getByRole('button', { name: 'Proceed to Pay' }).click()
await expectText(owner, 'Still to pay')
await owner.getByLabel('Cash given').fill('500'); await owner.getByRole('button', { name: 'Record payment' }).dblclick(); await expectText(owner, 'Paid in full')
must(Number(sql(`select count(*) from bills where order_id='${o13.order}'`)) === 1, 'one bill after a double-click')
must(Number(sql(`select count(*) from payments where bill_id in (select id from bills where order_id='${o13.order}')`)) === 1, 'one payment after a double-click')
await owner.getByRole('button', { name: 'Done' }).click(); await owner.getByRole('button', { name: '← Tables' }).click()
step('scenario 13: double-clicking Record payment creates exactly one bill and one payment')

// 14. another restaurant cannot see or touch these records
const other = `other${stamp}@e2e.test`
sql("insert into platform_settings(key,value) values ('registration_requires_approval','false') on conflict (key) do update set value='false'")   // this tenant only needs to exist for the cross-tenant check
const reg = await call()('POST', '/auth/register', { restaurantName: 'Other Place', ownerName: 'Om', email: other, password: PW }); must(reg.s === 200, `register ${reg.s}`)
sql("update platform_settings set value='true' where key='registration_requires_approval'")
const X = call(reg.j.accessToken)
for (const [m, path] of [['GET', `/orders/${o2.order}`], ['GET', `/orders/${o2.order}/bills`], ['GET', `/bills/${b2.j.id}`], ['POST', `/bills/${b6.j.id}/payments`], ['POST', `/bills/${b6.j.id}/void`], ['POST', `/orders/${o2.order}/cancel`]]) {
  const r = await X(m, path, m === 'POST' ? (path.endsWith('payments') ? { method: 'CASH', amount: '1.00' } : { reason: 'Not mine at all' }) : undefined); must(r.s === 404, `${m} ${path} gave ${r.s}, expected 404`)
}
step('scenario 14: another restaurant gets 404 on every order and bill URL')

await shellNavButton(owner, 'Primary', 'Staff').click()
const cashierMail = `cashier${stamp}@e2e.test`
await owner.getByLabel('Name', { exact: true }).fill('Ravi'); await owner.getByLabel('Email').fill(cashierMail)
await owner.getByLabel('Role').selectOption('CASHIER'); await owner.getByLabel('Temporary password').fill('cashier-pass-12')
await owner.getByRole('button', { name: 'Add staff member' }).click(); await owner.getByText(cashierMail, { exact: true }).waitFor({ timeout: 15000 }); step('owner adds a cashier')
const cashier = await (await browser.newContext({ viewport: { width: 1100, height: 800 } })).newPage(); watch(cashier, 'cashier')
await cashier.goto(BASE); await openSignIn(cashier); await cashier.getByLabel('Sign in as').selectOption('CASHIER')
await cashier.getByLabel('Email').fill(cashierMail); await cashier.getByLabel('Password', { exact: true }).fill('cashier-pass-12'); await cashier.getByRole('button', { name: 'Sign in', exact: true }).click()
await shellNavButton(cashier, 'Main', 'Menu').waitFor({ timeout: 15000 }).catch(async (e) => { console.log('cashier screen:', (await cashier.locator('body').innerText()).slice(0, 600)); throw e })
await shellNavButton(cashier, 'Main', 'Menu').click(); await expectText(cashier, 'Paneer Tikka')
if (await cashier.getByRole('button', { name: 'Staff' }).count()) errors.push('cashier: can see the Staff tab'); step('cashier signs in and has no staff controls')
await owner.getByRole('row').filter({ has: owner.getByText(cashierMail, { exact: true }) }).getByRole('button', { name: 'Disable' }).click(); await expectText(owner, 'Disabled')
await shellNavButton(cashier, 'Main', 'Settings').click()
await cashier.getByRole('button', { name: 'Sign in →' }).first().waitFor({ timeout: 15000 }); step('disabled cashier is thrown out on the next click')

// 8c. restaurant details validate GSTIN and save
await shellNavButton(owner, 'Main', 'Settings').click()
await owner.getByLabel('GSTIN').fill('NOT-A-GSTIN'); await owner.getByRole('button', { name: 'Save', exact: true }).click(); await expectText(owner, 'GSTIN must be 15 characters')
await owner.getByLabel('GSTIN').fill('27ABCDE1234F1Z5'); await owner.getByLabel('City').fill('Pune'); await owner.getByRole('button', { name: 'Save', exact: true }).click(); await expectText(owner, 'Saved.'); step('restaurant details validate and save')

// 8d. invoices, cancel and resume
await shellNavButton(owner, 'Primary', 'Subscription').click()
await owner.getByRole('row').filter({ has: owner.getByRole('cell', { name: 'Paid', exact: true }) }).getByRole('button', { name: 'View' }).click()
await expectText(owner, 'Invoice GL-INV-'); await owner.getByRole('button', { name: 'Close', exact: true }).click(); step('paid invoice is listed and can be opened')
await owner.getByRole('button', { name: 'Cancel plan' }).click(); await owner.getByRole('button', { name: 'Keep my plan' }).click()
await owner.getByRole('button', { name: 'Cancel plan' }).waitFor(); step('cancel and resume work')

// 8e2. plans, support access and platform team
await admin.getByRole('button', { name: 'Plans' }).click()
await admin.getByLabel('Code (letters, numbers, _)').fill('PRO'); await admin.getByLabel('Name', { exact: true }).fill('Pro')
await admin.getByLabel('Monthly ₹').last().fill('1500'); await admin.getByLabel('Yearly ₹').last().fill('15000')
await admin.getByRole('button', { name: 'Add plan' }).click(); await expectText(admin, 'Pro added.'); step('super admin adds a second plan')
await owner.reload(); await shellNavButton(owner, 'Primary', 'Subscription').click()
await owner.getByRole('button', { name: 'Switch to Pro' }).click(); await expectText(owner, 'You will move to Pro from your next invoice')
await owner.getByRole('button', { name: /Stay on/ }).click(); await owner.getByRole('button', { name: 'Switch to Pro' }).waitFor(); step('owner chooses a plan and can undo it')
await shellNavButton(owner, 'Main', 'Settings').click(); await owner.getByRole('button', { name: 'Allow support access' }).click(); await expectText(owner, 'Support can view until')
await admin.getByRole('button', { name: 'Support' }).click(); await admin.getByRole('button', { name: 'View', exact: true }).first().click()
await admin.getByRole('article', { name: /Support view of/ }).waitFor({ timeout: 8000 }).catch(async (e) => { console.log('ADMIN SCREEN:', (await admin.locator('main').innerText()).replace(/\n+/g, ' | ').slice(0, 1200), '| ACTIVE TAB:', await admin.locator('nav.tabs button.on').allInnerTexts(), '| URL:', admin.url()); throw e }); step('support sees the restaurant only after the owner allows it')
await owner.getByRole('button', { name: 'Stop now' }).click(); await owner.getByRole('button', { name: 'Stop now' }).waitFor({ state: 'detached' }); step('owner stops support access')
await admin.getByRole('button', { name: 'Team' }).click()
await admin.getByLabel('Name', { exact: true }).fill('Sam Support'); await admin.getByLabel('Email').fill(`support${stamp}@galla.test`)
await admin.getByLabel(/Temporary password/).fill('support-password-1'); await admin.getByRole('button', { name: 'Add', exact: true }).click(); await expectText(admin, `support${stamp}@galla.test`); step('super admin adds a support teammate')

// 8e. platform overview, restaurant detail: suspend and reactivate
await admin.getByRole('button', { name: 'Overview' }).click(); await expectText(admin, 'collected this month'); await expectText(admin, 'Monthly recurring revenue'); step('platform overview loads')
await admin.getByRole('button', { name: 'Restaurants' }).click()
await admin.getByLabel('Search').fill('Spice'); await admin.getByRole('row', { name: /Spice Hub/ }).first().getByRole('button', { name: 'Manage' }).click()
const manage = admin.getByRole('region', { name: 'Manage Spice Hub' }); await manage.waitFor()
const apply = async (action, reason) => { await manage.getByRole('combobox').first().selectOption(action); await manage.getByLabel(/^Reason/).fill(reason); await manage.getByRole('button', { name: 'Apply' }).click() }
await apply('suspend', 'testing the suspend flow'); await expectText(admin, 'Suspended')
await owner.reload(); await owner.getByRole('button', { name: 'Sign in →' }).first().waitFor({ timeout: 15000 }); step('suspended restaurant is signed out and cannot restore')
await apply('reactivate', 'testing the reactivate flow'); await manage.getByText(/Suspended/).waitFor({ state: 'detached' }); step('reactivation works')
await manage.getByRole('button', { name: /All restaurants/ }).click()

// 8g. onboarding with a temporary password, forced change, then help desk and manual payment
await admin.getByRole('button', { name: 'Onboard restaurant' }).click()
await admin.getByLabel('Restaurant name').fill('Onboarded Cafe'); await admin.getByLabel('Owner name').fill('Neha'); await admin.getByLabel('Owner email').fill(`onboard${stamp}@e2e.test`)
await admin.getByRole('button', { name: 'Create restaurant' }).click()
const temp = (await admin.getByLabel('Temporary password').innerText()).trim()
if (temp.length < 10) errors.push('platform: temporary password missing'); await admin.getByRole('button', { name: 'Done' }).click(); step('super admin onboards a restaurant and sees the temporary password once')
const neha = await (await browser.newContext({ viewport: { width: 1100, height: 800 } })).newPage(); watch(neha, 'onboarded')
await neha.goto(BASE); await openSignIn(neha); await neha.getByLabel('Email').fill(`onboard${stamp}@e2e.test`); await neha.getByLabel('Password', { exact: true }).fill(temp); await neha.getByRole('button', { name: 'Sign in', exact: true }).click()
await neha.getByRole('heading', { name: 'Choose a new password' }).waitFor({ timeout: 15000 })
if (await neha.getByRole('button', { name: 'Menu' }).count()) errors.push('onboarded: app reachable before the password was changed')
await neha.getByLabel('Temporary password').fill(temp); await neha.getByLabel(/^New password/).fill('brand-new-password-1'); await neha.getByLabel('Repeat new password').fill('brand-new-password-1')
await neha.getByRole('button', { name: 'Change password' }).click(); await expectText(neha, 'Free trial: 30 days left'); step('owner must change the temporary password before using the app')
await shellNavButton(neha, 'Main', 'Help').click()
await neha.getByLabel('Subject').fill('Printer will not print'); await neha.getByLabel('What happened?').fill('Nothing comes out of the kitchen printer'); await neha.getByRole('button', { name: 'Send to Galla support' }).click()
await expectText(neha, 'Printer will not print'); step('restaurant raises a support ticket')
await admin.getByRole('button', { name: 'Tickets' }).click(); await admin.getByRole('row', { name: /Printer will not print/ }).getByRole('button', { name: 'Open' }).click()
await admin.getByLabel('Message').fill('We are on it, please restart the printer'); await admin.getByRole('button', { name: 'Send', exact: true }).click(); await expectText(admin, 'We are on it')
await admin.getByLabel('Message').fill('secret-internal-note'); await admin.getByLabel(/Internal note/).check(); await admin.getByRole('button', { name: 'Send', exact: true }).click(); await expectText(admin, 'internal note')
await shellNavButton(neha, 'Main', 'Help').click(); await neha.getByRole('button', { name: 'Open' }).click(); await expectText(neha, 'We are on it')
if (await neha.getByText('secret-internal-note', { exact: true }).count()) errors.push('onboarded: internal note leaked to the restaurant'); step('support replies reach the restaurant and internal notes stay hidden')
await shellNavButton(neha, 'Primary', 'Subscription').click(); await neha.getByRole('button', { name: 'Pay now' }).click(); await neha.getByAltText('UPI payment QR code').waitFor()
await admin.getByRole('button', { name: 'Invoices' }).click(); await admin.getByRole('row', { name: /Onboarded Cafe/ }).getByRole('button', { name: 'Record payment' }).click()
await admin.getByLabel(/^Reference/).fill('BANK-REF-12345'); await admin.getByRole('form', { name: 'Record a payment' }).getByRole('button', { name: 'Record payment' }).click(); await expectText(admin, 'Payment recorded for'); step('super admin records a payment by hand and the invoice is settled')
await admin.getByRole('button', { name: 'Feedback' }).click(); await expectText(admin, 'Last 30 days'); step('feedback summary loads')

// 8f. platform admin turns on two-factor sign-in and must use the code afterwards
await admin.getByRole('button', { name: 'Security' }).click()
await admin.getByRole('button', { name: 'Turn on two-factor sign-in' }).click()
const secret = (await admin.locator('code').first().innerText()).trim()
await admin.getByLabel('6-digit code').fill(totp(secret, nowStep())); await admin.getByRole('button', { name: 'Confirm and turn on' }).click()
await expectText(admin, 'Save these recovery codes now'); step('two-factor turned on with recovery codes')
await admin.getByRole('button', { name: 'Sign out' }).click()
await openSignIn(admin); await platformCodeLogin(admin)
await admin.getByLabel(/Code from your authenticator app/).fill('000000'); await admin.getByRole('button', { name: 'Verify' }).click(); await expectText(admin, 'That code is not correct')
await admin.getByLabel(/Code from your authenticator app/).fill(totp(secret, nowStep() + 1)); await admin.getByRole('button', { name: 'Verify' }).click()
await admin.getByRole('button', { name: 'Overview' }).waitFor(); step('sign-in now asks for the emailed code and then the app code')

// 8. (plan 14.2 no. 8 and 22) restaurant UPI: only the owner adds accounts, the cashier shows a QR for the balance, "Payment received" makes the bill paid
must((await C('POST', '/payment-accounts', { outletId, label: 'Counter', vpa: 'shop@okbank', payeeName: 'Spice Hub' })).s === 403, 'a cashier cannot add a payment account')
const o8 = await mk(O, null, tikka); const b8 = await bill(O, o8.order)
const noAcct = await C('POST', `/bills/${b8.j.id}/upi-qr`, {}); must(noAcct.s === 422 && noAcct.j.code === 'NO_PAYMENT_ACCOUNT', `a QR needs a payment account (${noAcct.s})`)
must((await O('POST', '/payment-accounts', { outletId, label: 'Counter', vpa: 'shop@okbank', payeeName: 'Spice Hub' })).s === 201, 'owner adds a payment account')
await pay(O, b8.j.id, '50.00')
const q8 = await C('POST', `/bills/${b8.j.id}/upi-qr`, {}); must(q8.s === 201, `QR created ${q8.s}`)
must(q8.j.qrPayload.startsWith('upi://pay?pa=shop%40okbank'), 'the QR carries the restaurant UPI id')
const left = (await O('GET', `/bills/${b8.j.id}`)).j.remaining
must(Number(q8.j.amount) === Number(left) && Number(left) < Number(b8.j.grandTotal), 'the QR is for the balance, not the whole bill')
must((await O('GET', `/bills/${b8.j.id}`)).j.status !== 'PAID', 'a pending QR does not count as paid')
must((await C('POST', `/payments/${q8.j.paymentId}/confirm`, {})).s === 200, 'Payment received confirms it')
must((await O('GET', `/bills/${b8.j.id}`)).j.status === 'PAID', 'the bill is paid after confirmation')
must((await C('POST', `/payments/${q8.j.paymentId}/confirm`, {})).s === 409, 'a payment cannot be confirmed twice')
step('scenarios 8 and 22: payment account, QR for the balance, Payment received marks the bill paid')

// 11. day close: blocked by an open order, closes with a cash variance, refuses new work, reopens for the owner only
const o11 = await mk(O, null, chai)
const blocked = await M('POST', '/day-closing/close', { outletId, countedCash: '100', openingCash: '0', force: false }); must(blocked.s === 409 && blocked.j.code === 'OPEN_ORDERS', `open orders block the close (${blocked.s})`)
const closed = await O('POST', '/day-closing/close', { outletId, countedCash: '100', openingCash: '0', force: true }); must(closed.s === 201, `owner closes the day ${closed.s}`)
must(closed.j.status === 'CLOSED' || closed.j.id, 'the closing is recorded')
const closingId = closed.j.id ?? closed.j.closingId
const refused = await O('POST', '/orders', { outletId, orderType: 'TAKEAWAY' }); must(refused.s === 409 && refused.j.code === 'DAY_CLOSED', `a closed day takes no new orders (${refused.s})`)
must((await M('POST', `/day-closing/${closingId}/reopen`, { reason: 'Missed a bill' })).s === 403, 'a manager cannot reopen the day')
must((await O('POST', `/day-closing/${closingId}/reopen`, { reason: 'Missed a bill' })).s === 200, 'the owner reopens the day')
must((await O('POST', '/orders', { outletId, orderType: 'TAKEAWAY' })).s === 201, 'orders work again after reopening')
await O('POST', `/orders/${o11.order}/cancel`, { reason: 'e2e cleanup' })
step('scenario 11: open orders block the close, the close is forced by the owner, a closed day refuses orders, only the owner reopens')

// 9. phone-size layout has no sideways scroll
await owner.setViewportSize({ width: 390, height: 800 })
const overflow = await owner.evaluate(() => document.documentElement.scrollWidth > window.innerWidth)
if (overflow) errors.push('restaurant: horizontal scroll on a 390px screen')
await owner.screenshot({ path: 'shots/4-mobile.png' }); step('phone layout fits')

await browser.close()
if (errors.length) { console.error('BROWSER ERRORS:\n' + errors.join('\n')); process.exit(1) }
console.log('E2E passed with zero browser errors')
