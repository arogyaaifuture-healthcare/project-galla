import { type FormEvent, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'

type Cfg = { enabled: boolean; recipients: string[] }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')

/** The morning "running low" email: on or off, and who gets it (owners if left empty). */
export default function LowStockAlert({ outlet }: { outlet: string }) {
  const [on, setOn] = useState(true); const [emails, setEmails] = useState(''); const [ok, setOk] = useState<string | null>(null); const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  useEffect(() => { api<Cfg>(`/inventory/low-stock-alert?outletId=${outlet}`).then((c) => { setOn(c.enabled); setEmails((c.recipients ?? []).join(', ')) }).catch(() => undefined) }, [outlet])
  const list = () => emails.split(/[,\s;]+/).map((s) => s.trim()).filter(Boolean)
  async function save(e: FormEvent) {
    e.preventDefault(); setBusy(true); setErr(null); setOk(null)
    try { await api<Cfg>(`/inventory/low-stock-alert?outletId=${outlet}`, { method: 'PUT', body: JSON.stringify({ enabled: on, recipients: list() }) }); setOk('Saved.') } catch (x) { setErr(msg(x)) } finally { setBusy(false) }
  }
  async function sendNow() {
    setBusy(true); setErr(null); setOk(null)
    try { const r = await api<{ emailsQueued: number; lowItems: number }>(`/inventory/low-stock-alert/send?outletId=${outlet}`, { method: 'POST', body: '{}' }); setOk(r.lowItems === 0 ? 'Nothing is running low right now.' : `Email queued for ${r.emailsQueued} address(es).`) } catch (x) { setErr(msg(x)) } finally { setBusy(false) }
  }
  return (
    <form className="stack" onSubmit={(e) => void save(e)} aria-label="Low stock email">
      <h3>Running-low email</h3>
      <label className="row"><input type="checkbox" checked={on} onChange={(e) => setOn(e.target.checked)} /> Email me once a day when something is running low</label>
      <label>Send to (separate with commas; leave empty to email the owners)<input value={emails} onChange={(e) => setEmails(e.target.value)} placeholder="chef@example.com, buyer@example.com" /></label>
      {err && <div role="alert" className="alert">{err}</div>}{ok && <p role="status" className="ok">{ok}</p>}
      <div className="row"><button className="btn primary" type="submit" disabled={busy}>Save</button><button className="btn" type="button" disabled={busy} onClick={() => void sendNow()}>Send now</button></div>
    </form>)
}
