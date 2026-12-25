import { useCallback, useEffect, useState } from 'react'
import { api, newIdempotencyKey } from '../../lib/api'
import { day, rupees } from '../../lib/format'
import { msg } from '../HelpPage'

type Inv = { id: string; number: string; tenantId: string; restaurant: string; planName: string; cycle: string; status: string; total: string; dueAt: string | null; periodStart: string; periodEnd: string }
const STATUSES = ['', 'DUE', 'PAID', 'VOID']

/** Invoices across restaurants: record money received outside the UPI flow (idempotent), or void a mistaken invoice. */
export default function Invoices() {
  const [rows, setRows] = useState<Inv[] | null>(null); const [status, setStatus] = useState('DUE'); const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null)
  const [paying, setPaying] = useState<Inv | null>(null); const [key, setKey] = useState('')
  const load = useCallback(() => api<Inv[]>('/platform/invoices' + (status ? '?status=' + status : '')).then((r) => { setRows(r); setError(null) }).catch((e) => setError(msg(e))), [status])
  useEffect(() => { void load() }, [load])
  function startPay(i: Inv) { setPaying(i); setKey(newIdempotencyKey()); setOk(null) } // one key per opened form: re-submitting the same form replays, never double-records
  async function record(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (!paying) return; const f = new FormData(e.currentTarget); setError(null)
    try {
      await api(`/platform/invoices/${paying.id}/payments`, { method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify({ amount: paying.total, method: f.get('method'), reference: f.get('reference') || undefined, receivedAt: new Date(String(f.get('receivedAt'))).toISOString(), notes: f.get('notes') || undefined }) })
      setOk(`Payment recorded for ${paying.number}.`); setPaying(null); await load()
    } catch (err) { setError(msg(err)) }
  }
  async function voidInv(i: Inv) {
    const reason = window.prompt(`Reason for voiding ${i.number}:`); if (!reason) return; setError(null)
    try { await api(`/platform/invoices/${i.id}/void`, { method: 'POST', body: JSON.stringify({ reason }) }); setOk(`${i.number} voided.`); await load() } catch (err) { setError(msg(err)) }
  }
  const today = new Date().toLocaleDateString('en-CA')   // yyyy-mm-dd in the person's own time zone
  return (
    <section className="panel stack"><h2>Invoices</h2>
      {error && <div role="alert" className="alert">{error}</div>}{ok && <div role="status" className="ok">{ok}</div>}
      <label>Show<select value={status} onChange={(e) => setStatus(e.target.value)}>{STATUSES.map((s) => <option key={s} value={s}>{s === '' ? 'All' : s === 'DUE' ? 'Unpaid' : s === 'PAID' ? 'Paid' : 'Voided'}</option>)}</select></label>
      {paying && (
        <form className="stack" onSubmit={record} aria-label="Record a payment"><h3>Record payment for {paying.number} ({rupees(paying.total)})</h3>
          <p className="muted">Records the full invoice amount received outside the UPI flow. The restaurant’s plan activates straight away.</p>
          <label>Method<select name="method" defaultValue="BANK_TRANSFER"><option value="BANK_TRANSFER">Bank transfer</option><option value="UPI">UPI</option><option value="CASH">Cash</option><option value="CARD">Card</option><option value="OTHER">Other</option></select></label>
          <label>Received on<input name="receivedAt" type="date" defaultValue={today} max={today} required /></label>
          <label>Reference (UTR / transaction no.)<input name="reference" maxLength={80} /></label>
          <label>Notes<input name="notes" maxLength={300} /></label>
          <div className="inline"><button className="btn primary">Record payment</button><button type="button" className="btn" onClick={() => setPaying(null)}>Cancel</button></div>
        </form>)}
      {!rows ? <p role="status">Loading…</p> : rows.length === 0 ? <p className="muted">No invoices here.</p> : (
        <table className="tbl"><thead><tr><th>No.</th><th>Restaurant</th><th>Plan</th><th>Total</th><th>Due</th><th>Status</th><th /></tr></thead>
          <tbody>{rows.map((i) => <tr key={i.id}><td>{i.number}</td><td>{i.restaurant}</td><td>{i.planName} ({i.cycle.toLowerCase()})</td><td>{rupees(i.total)}</td><td>{day(i.dueAt)}</td><td>{i.status === 'DUE' ? 'Unpaid' : i.status === 'PAID' ? 'Paid' : 'Voided'}</td>
            <td className="actions">{i.status === 'DUE' && <><button className="btn primary" onClick={() => startPay(i)}>Record payment</button><button className="btn" onClick={() => void voidInv(i)}>Void</button></>}</td></tr>)}</tbody></table>)}
    </section>)
}
