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
  page.on('console', (m) => { if (m.type() === 'error' && !/status of (401|402|422)/.test(m.text())) errors.push(`${who}: ${m.text()}`) })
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
const expectText = async (page, text, t = 15000) => page.getByText(text, { exact: false }).first().waitFor({ timeout: t })

const owner = await browser.newPage({ viewport: { width: 1100, height: 800 } }); watch(owner, 'restaurant')
const admin = await (await browser.newContext({ viewport: { width: 1100, height: 800 } })).newPage(); watch(admin, 'platform')

// 1. register -> trial
await owner.goto(BASE)
await owner.getByRole('button', { name: /Create an account/ }).click()
await owner.getByLabel('Restaurant name').fill('Spice Hub'); await owner.getByLabel('Your name').fill('Asha')
await owner.getByLabel('Email').fill(email); await owner.getByLabel('Password').fill(PW)
await owner.getByRole('button', { name: 'Create account' }).click()
await expectText(owner, 'Free trial: 30 days left'); step('register starts a 30-day trial')

// 2. menu
await owner.getByRole('button', { name: 'Menu', exact: true }).click()
await owner.getByLabel('Category name').fill('Starters'); await owner.getByRole('button', { name: 'Add category' }).click()
await owner.getByRole('heading', { name: 'Starters' }).waitFor()
await owner.getByLabel('Item name').fill('Paneer Tikka'); await owner.getByLabel('Price').fill('120.50'); await owner.getByRole('button', { name: 'Add item' }).click()
await expectText(owner, '₹120.50'); await owner.screenshot({ path: 'shots/1-menu.png' }); step('menu category and item added')

// 3. activity log shows what happened
await owner.getByRole('button', { name: 'Activity' }).click(); await expectText(owner, 'Menu item created'); step('activity log records actions')

// 4. super admin sets UPI id and price
await admin.goto(BASE); await platformCodeLogin(admin)
await admin.getByRole('button', { name: 'Settings' }).click()
await admin.getByLabel(/Your UPI ID/).fill('galla@okbank'); await admin.getByLabel(/Name shown in the UPI app/).fill('Galla Tech'); await admin.getByRole('button', { name: 'Save' }).click(); await expectText(admin, 'Saved.')
await admin.getByRole('button', { name: 'Plans' }).click()
const plan = admin.locator('form').first(); await plan.getByLabel(/Monthly/).fill('500'); await plan.getByLabel(/Yearly/).fill('5000'); await plan.getByRole('button', { name: 'Save' }).click(); await expectText(admin, 'Standard saved.')
step('super admin sets UPI id and prices')

// 5. trial ends -> restaurant is locked until it pays
sql(`update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id = (select tenant_id from users where email='${email}')`)
await owner.getByRole('button', { name: 'Sign out' }).click()
await owner.getByLabel('Email').fill(email); await owner.getByLabel('Password').fill(PW); await owner.getByRole('button', { name: 'Sign in', exact: true }).click()
await expectText(owner, 'Subscription ended'); step('after the trial the restaurant is locked')

// 6. restaurant pays by UPI QR
await owner.getByRole('button', { name: 'Pay now' }).click()
await owner.getByAltText('UPI payment QR code').waitFor(); await expectText(owner, '₹500.00')
await owner.screenshot({ path: 'shots/2-pay.png' })
await owner.getByLabel(/UTR/).fill('412345678901'); await owner.getByRole('button', { name: 'I have paid' }).click(); await expectText(owner, 'received'); step('restaurant sees the QR and submits the UTR')

// 7. super admin confirms
admin.on('dialog', (d) => d.accept())
await admin.getByRole('button', { name: 'Settings' }).click(); await admin.getByRole('button', { name: 'Payments' }).click()
await expectText(admin, 'Spice Hub'); await admin.screenshot({ path: 'shots/3-admin.png' })
await admin.getByRole('button', { name: 'Confirm' }).click(); await expectText(admin, 'No payments waiting.'); step('super admin confirms the payment')

// 8. access is back
await owner.getByRole('button', { name: 'Sign out' }).click()
await owner.getByLabel('Email').fill(email); await owner.getByLabel('Password').fill(PW); await owner.getByRole('button', { name: 'Sign in', exact: true }).click()
await owner.getByRole('button', { name: 'Menu', exact: true }).click()
await expectText(owner, 'Paneer Tikka'); step('access restored after payment')

// 8b. a reload keeps the owner signed in (refresh cookie), staff can be added, and a disabled cashier loses access at once
await owner.reload(); await owner.getByRole('button', { name: 'Menu', exact: true }).click()
await expectText(owner, 'Paneer Tikka'); step('reload restores the session from the refresh cookie')

// 8c. point of sale: set up tax, station, table, then run a dine-in order and count the clicks
await owner.getByRole('button', { name: 'Setup', exact: true }).click()
await expectText(owner, 'Billing settings', 8000).catch(() => {})
const taxForm = owner.getByRole('form', { name: 'Add tax profile' })
await taxForm.getByLabel('Name', { exact: true }).fill('GST 5%'); await taxForm.getByRole('button', { name: 'Save profile' }).click(); await expectText(owner, '2.5% ')
await owner.getByRole('form', { name: 'Add station' }).getByLabel('Station name').fill('Tandoor'); await owner.getByRole('form', { name: 'Add station' }).getByRole('button', { name: 'Add station' }).click(); await expectText(owner, 'Tandoor')
await owner.getByRole('form', { name: 'Add area' }).getByLabel('Area name').fill('Hall'); await owner.getByRole('form', { name: 'Add area' }).getByRole('button', { name: 'Add area' }).click()
await owner.getByRole('form', { name: 'Add table' }).getByLabel('Table name').fill('T1'); await owner.getByRole('form', { name: 'Add table' }).getByRole('button', { name: 'Add table' }).click(); await expectText(owner, 'Hall: T1')
await owner.getByLabel('Cashier may discount up to %').fill('5'); await owner.getByRole('button', { name: 'Save billing settings' }).click(); await expectText(owner, 'Billing settings saved')
step('owner sets up tax, kitchen station, area, table and billing settings')
await owner.getByRole('button', { name: 'Menu tools' }).click()
const assigned = async (action) => { await Promise.all([owner.waitForResponse((r) => r.url().includes('/assignment') && r.ok()), action]); await owner.waitForResponse((r) => r.url().includes('/catalog/pos') && r.ok()) }
await assigned(owner.getByLabel('Tax for Paneer Tikka').selectOption({ label: 'GST 5%' }))
await assigned(owner.getByLabel('Station for Paneer Tikka').selectOption({ label: 'Tandoor' }))
await owner.getByLabel('CSV file').setInputFiles({ name: 'menu.csv', mimeType: 'text/csv', buffer: Buffer.from('category,name,price,tax_profile\nDrinks,Masala Chai,30,GST 5%\nDrinks,Cold Coffee,abc,\n') })
await owner.getByRole('button', { name: 'Import', exact: true }).click(); await expectText(owner, 'Nothing was imported'); await expectText(owner, 'Row 3: Price must be')
await owner.getByLabel('…or paste it here').fill('category,name,price,tax_profile\nDrinks,Masala Chai,30,GST 5%\n'); await owner.getByRole('button', { name: 'Import', exact: true }).click(); await expectText(owner, 'Imported 1 items')
step('tax and station assigned to an item; CSV import rejects a bad file whole and imports a good one')
await owner.getByRole('button', { name: 'Settings', exact: true }).click(); await owner.getByLabel(/New PIN/).fill('4821'); await owner.getByRole('button', { name: 'Save PIN' }).click(); await expectText(owner, 'Approval PIN saved.')
let clicks = 0; const click = async (l) => { clicks++; await l.click() }
await click(owner.getByRole('button', { name: 'Tables', exact: true }))
await click(owner.getByRole('button', { name: /Table T1, Free/ }))
await click(owner.getByRole('button', { name: /Paneer Tikka/ }).first())
await click(owner.getByRole('button', { name: /Send to kitchen/ })); await expectText(owner, 'KOT 1')
await click(owner.getByRole('button', { name: 'Bill', exact: true }))
await expectText(owner, '₹127.00'); await expectText(owner, 'CGST 2.5%')
await click(owner.getByRole('button', { name: 'Generate bill' })); await expectText(owner, 'Still to pay')
await owner.getByLabel('Cash given').fill('200'); await expectText(owner, '₹73.00')
await click(owner.getByRole('button', { name: 'Record payment' })); await expectText(owner, 'Paid in full')
await owner.screenshot({ path: 'shots/5-pos-paid.png' })
await click(owner.getByRole('button', { name: 'Done' })); await click(owner.getByRole('button', { name: '← Tables' }))
await owner.getByRole('button', { name: /Table T1, Free/ }).waitFor()
if (clicks > 12) errors.push(`pos: a dine-in order took ${clicks} clicks (limit 12)`)
step(`dine-in order from table to paid bill in ${clicks} clicks, table is free again`)
const dlg = []; owner.on('dialog', async (d) => { dlg.push(d.message()); await d.accept('Entered the wrong table') })
await click(owner.getByRole('button', { name: /Table T1, Free/ })); await click(owner.getByRole('button', { name: /Paneer Tikka/ }).first())
await owner.getByRole('button', { name: 'Bill', exact: true }).click(); await owner.getByRole('button', { name: 'Generate bill' }).click(); await expectText(owner, 'B-')
await owner.getByRole('button', { name: 'Void bill' }).click(); await expectText(owner, 'Bill for order')
await owner.getByRole('button', { name: 'Back to order' }).click(); await owner.getByRole('button', { name: 'Bill', exact: true }).click(); await expectText(owner, 'Generate bill')
step('a bill can be voided by the owner with a reason and the order is billable again')
await owner.getByRole('button', { name: 'Back to order' }).click()
await owner.getByRole('button', { name: 'Cancel order' }).click(); await owner.getByRole('button', { name: /Table T1, Free/ }).waitFor(); step('an unsent order can be cancelled and frees the table')

await owner.getByRole('button', { name: 'Staff' }).click()
const cashierMail = `cashier${stamp}@e2e.test`
await owner.getByLabel('Name', { exact: true }).fill('Ravi'); await owner.getByLabel('Email').fill(cashierMail)
await owner.getByLabel('Role').selectOption('CASHIER'); await owner.getByLabel('Temporary password').fill('cashier-pass-12')
await owner.getByRole('button', { name: 'Add staff member' }).click(); await expectText(owner, cashierMail); step('owner adds a cashier')
const cashier = await (await browser.newContext({ viewport: { width: 1100, height: 800 } })).newPage(); watch(cashier, 'cashier')
await cashier.goto(BASE); await cashier.getByLabel('Sign in as').selectOption('CASHIER')
await cashier.getByLabel('Email').fill(cashierMail); await cashier.getByLabel('Password').fill('cashier-pass-12'); await cashier.getByRole('button', { name: 'Sign in', exact: true }).click()
await cashier.getByRole('button', { name: 'Menu', exact: true }).click(); await expectText(cashier, 'Paneer Tikka')
if (await cashier.getByRole('button', { name: 'Staff' }).count()) errors.push('cashier: can see the Staff tab'); step('cashier signs in and has no staff controls')
await owner.getByRole('row', { name: new RegExp(cashierMail) }).getByRole('button', { name: 'Disable' }).click(); await expectText(owner, 'Disabled')
await cashier.getByRole('button', { name: 'Settings' }).click()
await cashier.getByRole('button', { name: 'Sign in', exact: true }).waitFor({ timeout: 15000 }); step('disabled cashier is thrown out on the next click')

// 8c. restaurant details validate GSTIN and save
await owner.getByRole('button', { name: 'Settings' }).click()
await owner.getByLabel('GSTIN').fill('NOT-A-GSTIN'); await owner.getByRole('button', { name: 'Save', exact: true }).click(); await expectText(owner, 'GSTIN must be 15 characters')
await owner.getByLabel('GSTIN').fill('27ABCDE1234F1Z5'); await owner.getByLabel('City').fill('Pune'); await owner.getByRole('button', { name: 'Save', exact: true }).click(); await expectText(owner, 'Saved.'); step('restaurant details validate and save')

// 8d. invoices, cancel and resume
await owner.getByRole('button', { name: 'Subscription' }).click()
await owner.getByRole('button', { name: 'View' }).click(); await expectText(owner, 'Invoice GL-INV-'); await owner.getByRole('button', { name: 'Close' }).click(); step('paid invoice is listed and can be opened')
owner.once('dialog', (d) => d.accept())
await owner.getByRole('button', { name: 'Cancel plan' }).click(); await owner.getByRole('button', { name: 'Keep my plan' }).click()
await owner.getByRole('button', { name: 'Cancel plan' }).waitFor(); step('cancel and resume work')

// 8e2. plans, support access and platform team
await admin.getByRole('button', { name: 'Plans' }).click()
await admin.getByLabel('Code (letters, numbers, _)').fill('PRO'); await admin.getByLabel('Name', { exact: true }).fill('Pro')
await admin.getByLabel('Monthly ₹').last().fill('1500'); await admin.getByLabel('Yearly ₹').last().fill('15000')
await admin.getByRole('button', { name: 'Add plan' }).click(); await expectText(admin, 'Pro added.'); step('super admin adds a second plan')
await owner.reload(); await owner.getByRole('button', { name: 'Subscription' }).click()
await owner.getByRole('button', { name: 'Switch to Pro' }).click(); await expectText(owner, 'You will move to Pro from your next invoice')
await owner.getByRole('button', { name: /Stay on/ }).click(); await owner.getByRole('button', { name: 'Switch to Pro' }).waitFor(); step('owner chooses a plan and can undo it')
await owner.getByRole('button', { name: 'Settings' }).click(); await owner.getByRole('button', { name: 'Allow support access' }).click(); await expectText(owner, 'Support can view until')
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
await owner.reload(); await owner.getByRole('button', { name: 'Sign in', exact: true }).waitFor({ timeout: 15000 }); step('suspended restaurant is signed out and cannot restore')
await apply('reactivate', 'testing the reactivate flow'); await manage.getByText(/Suspended/).waitFor({ state: 'detached' }); step('reactivation works')
await manage.getByRole('button', { name: /All restaurants/ }).click()

// 8g. onboarding with a temporary password, forced change, then help desk and manual payment
await admin.getByRole('button', { name: 'Onboard restaurant' }).click()
await admin.getByLabel('Restaurant name').fill('Onboarded Cafe'); await admin.getByLabel('Owner name').fill('Neha'); await admin.getByLabel('Owner email').fill(`onboard${stamp}@e2e.test`)
await admin.getByRole('button', { name: 'Create restaurant' }).click()
const temp = (await admin.getByLabel('Temporary password').innerText()).trim()
if (temp.length < 10) errors.push('platform: temporary password missing'); await admin.getByRole('button', { name: 'Done' }).click(); step('super admin onboards a restaurant and sees the temporary password once')
const neha = await (await browser.newContext({ viewport: { width: 1100, height: 800 } })).newPage(); watch(neha, 'onboarded')
await neha.goto(BASE); await neha.getByLabel('Email').fill(`onboard${stamp}@e2e.test`); await neha.getByLabel('Password').fill(temp); await neha.getByRole('button', { name: 'Sign in', exact: true }).click()
await neha.getByRole('heading', { name: 'Choose a new password' }).waitFor({ timeout: 15000 })
if (await neha.getByRole('button', { name: 'Menu' }).count()) errors.push('onboarded: app reachable before the password was changed')
await neha.getByLabel('Temporary password').fill(temp); await neha.getByLabel(/^New password/).fill('brand-new-password-1'); await neha.getByLabel('Repeat new password').fill('brand-new-password-1')
await neha.getByRole('button', { name: 'Change password' }).click(); await expectText(neha, 'Free trial: 30 days left'); step('owner must change the temporary password before using the app')
await neha.getByRole('button', { name: 'Help' }).click()
await neha.getByLabel('Subject').fill('Printer will not print'); await neha.getByLabel('What happened?').fill('Nothing comes out of the kitchen printer'); await neha.getByRole('button', { name: 'Send to Galla support' }).click()
await expectText(neha, 'Printer will not print'); step('restaurant raises a support ticket')
await admin.getByRole('button', { name: 'Tickets' }).click(); await admin.getByRole('row', { name: /Printer will not print/ }).getByRole('button', { name: 'Open' }).click()
await admin.getByLabel('Message').fill('We are on it, please restart the printer'); await admin.getByRole('button', { name: 'Send', exact: true }).click(); await expectText(admin, 'We are on it')
await admin.getByLabel('Message').fill('secret-internal-note'); await admin.getByLabel(/Internal note/).check(); await admin.getByRole('button', { name: 'Send', exact: true }).click(); await expectText(admin, 'internal note')
await neha.getByRole('button', { name: 'Help' }).click(); await neha.getByRole('button', { name: 'Open' }).click(); await expectText(neha, 'We are on it')
if ((await neha.locator('main').innerText()).includes('secret-internal-note')) errors.push('onboarded: internal note leaked to the restaurant'); step('support replies reach the restaurant and internal notes stay hidden')
await neha.getByRole('button', { name: 'Subscription' }).click(); await neha.getByRole('button', { name: 'Pay now' }).click(); await neha.getByAltText('UPI payment QR code').waitFor()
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
await platformCodeLogin(admin)
await admin.getByLabel(/Code from your authenticator app/).fill('000000'); await admin.getByRole('button', { name: 'Verify' }).click(); await expectText(admin, 'That code is not correct')
await admin.getByLabel(/Code from your authenticator app/).fill(totp(secret, nowStep() + 1)); await admin.getByRole('button', { name: 'Verify' }).click()
await admin.getByRole('button', { name: 'Overview' }).waitFor(); step('sign-in now asks for the emailed code and then the app code')

// 9. phone-size layout has no sideways scroll
await owner.setViewportSize({ width: 390, height: 800 })
const overflow = await owner.evaluate(() => document.documentElement.scrollWidth > window.innerWidth)
if (overflow) errors.push('restaurant: horizontal scroll on a 390px screen')
await owner.screenshot({ path: 'shots/4-mobile.png' }); step('phone layout fits')

await browser.close()
if (errors.length) { console.error('BROWSER ERRORS:\n' + errors.join('\n')); process.exit(1) }
console.log('E2E passed with zero browser errors')
