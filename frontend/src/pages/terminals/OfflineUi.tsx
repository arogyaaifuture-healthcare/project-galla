import { useEffect, useState } from 'react'
import { api } from '../../lib/api'
import { lockMessage } from '../../lib/offline/guard'
import type { StaffEntry } from '../../lib/offline/db'
import { checkLocalAgent, getLocalPrintToken, setLocalPrintToken } from '../../lib/offline/localPrint'
import { recentLog } from '../../lib/offline/log'
import { checkPin, hasPin, listStaff, removePin, setPin, validPin } from '../../lib/offline/quickPin'
import { Modal } from '../../components/ui/Modal'
import { downloadText, exportUnsynced, queueAge } from '../../lib/offline/sync'
import type { OfflineSupport } from './useOfflineSupport'
import './terminals.css'

async function saveUnsynced(o: OfflineSupport): Promise<string> {
  if (!o.terminal) return 'This device is not a paired counter.'
  const e = await exportUnsynced(o.terminal)
  if (e.count === 0) return 'Everything on this counter has already reached Galla. Nothing to download.'
  downloadText(e.filename, e.json); return `Downloaded ${e.count} order${e.count === 1 ? '' : 's'} that Galla does not have yet. Keep the file safe.`
}

/** A thin strip above the pages of a paired counter: offline, waiting to send, or stuck. Shows nothing when all is well. */
export function SyncBanner({ o }: { o: OfflineSupport }) {
  const [switching, setSwitching] = useState(false)
  if (!o.terminal) return null
  const { pending, parked, oldestAt } = o.summary
  const age = queueAge(oldestAt)
  const quiet = !o.offline && pending === 0 && parked === 0
  if (quiet && !o.idleLocked) return null
  return (
    <div className="sync-strip" aria-live="polite">
      {o.offline && <div role="status" className="banner warn">No internet. You can keep taking orders and bills here; they are saved on this counter and sent when the internet is back.{pending > 0 && ` ${pending} waiting to be sent.`}{' '}
        <span>Working as <strong>{o.acting?.name ?? 'the signed-in user'}</strong>. </span><button className="link" onClick={() => setSwitching(true)}>Switch cashier</button></div>}
      {!o.offline && pending > 0 && <div role="status" className={`banner ${age === 'red' ? 'bad' : age === 'amber' ? 'warn' : 'info'}`} data-age={age}>{pending} order{pending === 1 ? '' : 's'} waiting to be sent to Galla{age !== 'fresh' && ` (the oldest is more than ${age === 'red' ? '12 hours' : 'an hour'} old)`}. <button className="link" onClick={() => void o.sendNow()}>Send now</button></div>}
      {o.offline && pending > 0 && age !== 'fresh' && <div role="status" className={`banner ${age === 'red' ? 'bad' : 'warn'}`} data-age={age}>The oldest waiting order is more than {age === 'red' ? '12 hours' : 'an hour'} old. Get this counter online soon so nothing is held back.</div>}
      {parked > 0 && <div role="alert" className="banner bad">{parked} order{parked === 1 ? ' was' : 's were'} not accepted by Galla. Nothing is lost: it stays on this counter and the owner can see it on the Terminals page. <button className="link" onClick={() => void o.sendNow(true)}>Try again</button></div>}
      {(switching || o.idleLocked) && <QuickPinDialog o={o} locked={o.idleLocked} onClose={() => setSwitching(false)} />}
    </div>)
}

/** Choose a person and type their quick PIN. Used to switch cashier and to unlock a counter left alone. */
export function QuickPinDialog({ o, locked, onClose }: { o: OfflineSupport; locked: boolean; onClose: () => void }) {
  const tenantId = o.terminal?.tenantId ?? ''
  const [people, setPeople] = useState<StaffEntry[]>([]); const [who, setWho] = useState(''); const [pin, setPinText] = useState(''); const [msg, setMsg] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  useEffect(() => { void listStaff(tenantId).then((l) => { const withPin = l.filter((p) => p.hash); setPeople(withPin); setWho((w) => w || withPin[0]?.userId || '') }) }, [tenantId, o.pinVersion])
  async function submit(e: React.FormEvent) {
    e.preventDefault(); if (!who) return; setBusy(true); setMsg(null)
    try {
      const r = await checkPin(tenantId, who, pin); setPinText('')
      if (r.result === 'ok') { o.unlock(r.user); onClose() }
      else if (r.result === 'wrong') setMsg(`That PIN is not right. ${r.left} ${r.left === 1 ? 'try' : 'tries'} left.`)
      else if (r.result === 'disabled') { o.pinChanged(); setMsg('This PIN is switched off after too many wrong tries. Sign in with the password when the internet is back.') }
      else setMsg('No PIN is set for this person on this counter.')
    } finally { setBusy(false) }
  }
  return (
    <Modal title={locked ? 'Counter locked' : 'Switch cashier'} size="sm" isForm onClose={locked ? () => undefined : onClose}>
      <form className="stack" onSubmit={(e) => void submit(e)}>
        {locked && <p>This counter was not used for 10 minutes. Type your PIN to carry on.</p>}
        {people.length === 0 ? <p>No quick PIN is set on this counter yet. Sign in once with the password, then set a PIN in Settings → Billing without internet.</p> : (
          <>
            <label>Who is working<select value={who} onChange={(e) => { setWho(e.target.value); setMsg(null) }}>{people.map((p) => <option key={p.userId} value={p.userId} disabled={p.disabled}>{p.name} ({p.role.toLowerCase()}){p.disabled ? ' – PIN off' : ''}</option>)}</select></label>
            <label>PIN<input type="password" inputMode="numeric" autoComplete="off" maxLength={6} value={pin} onChange={(e) => setPinText(e.target.value.replace(/\D/g, ''))} autoFocus /></label>
          </>)}
        {msg && <p role="alert">{msg}</p>}
        <div className="row"><button className="btn primary" disabled={busy || !who || !validPin(pin)}>Continue</button>{!locked && <button type="button" className="btn" onClick={onClose}>Cancel</button>}</div>
      </form>
    </Modal>)
}

/** Replaces the page when the offline limit has passed or the clock was set back. The unsent orders can still be saved to a file from here. */
export function OfflineLocked({ o }: { o: OfflineSupport }) {
  const [note, setNote] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  async function retry() { setBusy(true); setNote(null); try { await api('/outlets'); setNote('Connected. Starting again…') } catch { setNote('Still no connection. Check the internet and try again.') } finally { setBusy(false); await o.sendNow() } }
  return (
    <section className="panel stack" role="alert" aria-label="Billing paused">
      <h2>Billing is paused on this counter</h2>
      <p>{lockMessage(o.lock, o.maxHours)}</p>
      <div className="row"><button className="btn primary" disabled={busy} onClick={() => void retry()}>Check the connection</button><button className="btn" onClick={() => void saveUnsynced(o).then(setNote)}>Download unsent orders</button></div>
      {note && <p role="status">{note}</p>}
    </section>)
}

/** Settings card of a paired counter: what is waiting, and the tools to send or save it. */
export function OfflineCard({ o }: { o: OfflineSupport }) {
  const [note, setNote] = useState<string | null>(null)
  const [lines, setLines] = useState<{ at: number; text: string }[]>([])
  const tenantId = o.terminal?.tenantId
  useEffect(() => { if (tenantId) void recentLog(tenantId, 20).then(setLines) }, [tenantId, o.summary, o.pinVersion])
  if (!o.terminal) return null
  const { pending, parked, synced, lastError } = o.summary
  return (
    <section className="panel stack" aria-label="Offline billing">
      <h2>Billing without internet</h2>
      <p>This device is the counter <strong>{o.terminal.name}</strong> (bill letter {o.terminal.seriesCode}). It can keep billing for up to {o.maxHours} hours without internet.</p>
      <ul className="muted">
        <li>{pending} waiting to be sent</li>
        <li>{parked} not accepted by Galla{lastError && parked > 0 ? ` (${lastError})` : ''}</li>
        <li>{synced} sent and kept on this counter for a few days</li>
      </ul>
      <div className="row">
        <button className="btn" disabled={pending + parked === 0} onClick={() => void o.sendNow(true).then(() => setNote('Sending…'))}>Send now</button>
        <button className="btn" onClick={() => void saveUnsynced(o).then(setNote)}>Download unsent orders</button>
      </div>
      {note && <p role="status">{note}</p>}
      {o.protection !== 'protected' && <p className="muted" role="note">{o.protection === 'not-protected' ? 'This browser may clear the saved data of this counter if the device runs short of space.' : 'This browser cannot promise to keep the saved data of this counter.'} Send unsent orders as often as you can, and download them before clearing browser data.</p>}
      <PinForm o={o} />
      <LocalPrintForm />
      {lines.length > 0 && <details><summary>Recent activity on this counter</summary><ul className="muted">{lines.map((l, i) => <li key={i}>{new Date(l.at).toLocaleString()} – {l.text}</li>)}</ul></details>}
      <p className="muted">UPI payments use the restaurant’s own QR and are confirmed by the cashier, like online. Voiding a bill, cancelling an order or a line the kitchen already has, moving an order to another table, and discounts above a cashier’s limit need the internet.</p>
    </section>)
}

/** Lets the signed-in person set, change or remove their quick PIN for this counter. Only a salted hash of it is saved here. */
function PinForm({ o }: { o: OfflineSupport }) {
  const [pin, setPinText] = useState(''); const [again, setAgain] = useState(''); const [msg, setMsg] = useState<string | null>(null); const [has, setHas] = useState(false)
  const tenantId = o.terminal?.tenantId ?? ''; const userId = o.signedInUserId
  useEffect(() => { void hasPin(tenantId, userId).then(setHas) }, [tenantId, userId, o.pinVersion])
  async function save(e: React.FormEvent) {
    e.preventDefault()
    if (!validPin(pin)) return setMsg('Use 4 to 6 digits.')
    if (pin !== again) return setMsg('The two PINs are not the same.')
    const r = await setPin(tenantId, userId, pin); setPinText(''); setAgain('')
    setMsg(r === 'ok' ? 'PIN saved on this counter.' : 'Sign in again first, then set the PIN.'); o.pinChanged()
  }
  return (
    <form className="stack" onSubmit={(e) => void save(e)} aria-label="Quick PIN">
      <h3>Quick PIN {has && <span className="muted">(set)</span>}</h3>
      <p className="muted">A 4 to 6 digit PIN lets you, or a colleague, switch cashier on this counter when there is no internet. It works only here, and only offline. After 5 wrong tries it stops until you sign in with your password.</p>
      <div className="row">
        <label>New PIN<input type="password" inputMode="numeric" autoComplete="new-password" maxLength={6} value={pin} onChange={(e) => setPinText(e.target.value.replace(/\D/g, ''))} /></label>
        <label>Type it again<input type="password" inputMode="numeric" autoComplete="new-password" maxLength={6} value={again} onChange={(e) => setAgain(e.target.value.replace(/\D/g, ''))} /></label>
        <button className="btn" disabled={!pin || !again}>Save PIN</button>
        {has && <button type="button" className="btn" onClick={() => void removePin(tenantId, userId).then(() => { setMsg('PIN removed from this counter.'); o.pinChanged() })}>Remove PIN</button>}
      </div>
      {msg && <p role="status">{msg}</p>}
    </form>)
}

/** Asked when someone signs out of a counter that still holds orders Galla does not have. Sending needs the sign-in, so a plain sign-out would strand them. */
export function SignOutConfirm({ o, canForce, onCancel, onSignOut }: { o: OfflineSupport; canForce: boolean; onCancel: () => void; onSignOut: () => void }) {
  const [note, setNote] = useState<string | null>(null); const waiting = o.summary.pending + o.summary.parked
  async function sendFirst() { setNote('Sending…'); await o.sendNow(true); setNote('Checked. If it says orders are still waiting, try again in a moment.') }
  return (
    <Modal title="Orders not sent yet" size="sm" onClose={onCancel}>
      <div className="stack">
        <p>{waiting} order{waiting === 1 ? ' is' : 's are'} still on this counter and Galla does not have {waiting === 1 ? 'it' : 'them'} yet. They are sent only while someone is signed in here.</p>
        {o.offline && <p>There is no internet right now, so they cannot be sent.</p>}
        {note && <p role="status">{note}</p>}
        <div className="row">
          <button className="btn primary" disabled={o.offline} onClick={() => void sendFirst()}>Send now</button>
          {waiting === 0 && <button className="btn" onClick={onSignOut}>Sign out</button>}
          {canForce && waiting > 0 && <button className="btn" onClick={() => void saveUnsynced(o).then((m) => { setNote(m); onSignOut() })}>Download them and sign out</button>}
          <button className="btn" onClick={onCancel}>Stay signed in</button>
        </div>
        {!canForce && <p className="muted">Only the owner or a manager can sign out while orders are unsent.</p>}
      </div>
    </Modal>)
}

/** The print agent's token for printing with no internet. Kept only on this device. */
function LocalPrintForm() {
  const [token, setToken] = useState(getLocalPrintToken() ?? ''); const [msg, setMsg] = useState<string | null>(null)
  async function save(e: React.FormEvent) {
    e.preventDefault(); setLocalPrintToken(token); if (!token.trim()) { setMsg('Printing without internet is switched off on this counter.'); return }
    setMsg('Checking…'); const r = await checkLocalAgent(token.trim())
    setMsg(r === 'OK' ? 'The print agent answered. Bills and kitchen tickets will print without internet.' : r === 'TOKEN_REFUSED' ? 'The print agent did not accept this token.' : r === 'NOT_REACHABLE' ? 'Saved, but the print agent did not answer. Start it on this PC. Until then the print dialog is used.' : typeof r === 'object' ? `The agent answered, but has no printer set for: ${r.missing.map((m) => (m === 'BILL' ? 'bills' : 'kitchen tickets')).join(' and ')}.` : 'Enter the token first.')
  }
  return (
    <form className="stack" onSubmit={(e) => void save(e)} aria-label="Print without internet">
      <h3>Printing without internet</h3>
      <p className="muted">If the Galla print agent runs on this PC, paste its local token here. Bills and kitchen tickets then print straight to your thermal printer even with no internet. Leave it empty to use the browser print dialog.</p>
      <div className="row"><label>Print agent token<input type="password" autoComplete="off" value={token} onChange={(e) => setToken(e.target.value)} /></label><button className="btn">Save and test</button></div>
      {msg && <p role="status">{msg}</p>}
    </form>)
}
