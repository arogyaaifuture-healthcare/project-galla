import { useState } from 'react'
import { api } from '../../lib/api'
import { lockMessage } from '../../lib/offline/guard'
import { downloadText, exportUnsynced } from '../../lib/offline/sync'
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
  if (!o.terminal) return null
  const { pending, parked } = o.summary
  if (!o.offline && pending === 0 && parked === 0) return null
  return (
    <div className="sync-strip" aria-live="polite">
      {o.offline && <div role="status" className="banner warn">No internet. You can keep taking orders and bills here; they are saved on this counter and sent when the internet is back.{pending > 0 && ` ${pending} waiting to be sent.`}</div>}
      {!o.offline && pending > 0 && <div role="status" className="banner info">{pending} order{pending === 1 ? '' : 's'} waiting to be sent to Galla. <button className="link" onClick={() => void o.sendNow()}>Send now</button></div>}
      {parked > 0 && <div role="alert" className="banner bad">{parked} order{parked === 1 ? ' was' : 's were'} not accepted by Galla. Nothing is lost: it stays on this counter and the owner can see it on the Terminals page. <button className="link" onClick={() => void o.sendNow(true)}>Try again</button></div>}
    </div>)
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
      <p className="muted">UPI payments, voiding a bill, cancelling an order the kitchen already has, and discounts above a cashier’s limit need the internet.</p>
    </section>)
}
