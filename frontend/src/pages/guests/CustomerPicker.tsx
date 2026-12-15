import { useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import type { Customer, CustomerRow } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** Finds a customer by name or phone, or adds a new one. Used on the bill to attach a guest to the order. */
export default function CustomerPicker({ onPick, onCancel }: { onPick: (c: Customer) => void; onCancel: () => void }) {
  const [q, setQ] = useState(''); const [rows, setRows] = useState<CustomerRow[]>([])
  const [adding, setAdding] = useState(false); const [name, setName] = useState(''); const [phone, setPhone] = useState('')
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  useEffect(() => {
    if (q.trim().length < 2) { setRows([]); return }
    let live = true
    const t = setTimeout(() => { api<CustomerRow[]>('/customers?q=' + encodeURIComponent(q.trim())).then((r) => { if (live) setRows(r) }).catch((e) => { if (live) setError(msg(e)) }) }, 250)
    return () => { live = false; clearTimeout(t) }
  }, [q])
  async function pick(id: string) {
    setBusy(true); setError(null)
    try { onPick((await api<{ customer: Customer }>('/customers/' + id)).customer) } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  async function create(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null)
    try { onPick(await api<Customer>('/customers', { method: 'POST', body: JSON.stringify({ name: name.trim(), phone: phone.trim() }) })) } catch (er) { setError(msg(er)) } finally { setBusy(false) }
  }
  return (
    <div className="stack" aria-label="Find customer">
      {error && <div role="alert" className="alert">{error}</div>}
      {!adding ? (<>
        <label>Name or phone<input value={q} onChange={(e) => setQ(e.target.value)} autoFocus placeholder="Type at least 2 letters or digits" /></label>
        <ul className="plain">{rows.map((r) => <li key={r.id} className="row between"><span>{r.name} · {r.phone}{Number(r.balance) > 0 ? ` · owes ${rupees(r.balance)}` : ''}{r.points > 0 ? ` · ${r.points} pts` : ''}</span><button type="button" className="btn" disabled={busy} onClick={() => void pick(r.id)}>Select</button></li>)}</ul>
        {q.trim().length >= 2 && rows.length === 0 && <p className="muted">No customer found.</p>}
        <div className="row"><button type="button" className="btn" onClick={() => { setAdding(true); setName(/\d/.test(q) ? '' : q); setPhone(/\d/.test(q) ? q : '') }}>New customer</button><button type="button" className="btn" onClick={onCancel}>Cancel</button></div>
      </>) : (
        <form className="stack" onSubmit={create}>
          <label>Name<input value={name} onChange={(e) => setName(e.target.value)} maxLength={120} required /></label>
          <label>Phone<input value={phone} onChange={(e) => setPhone(e.target.value)} inputMode="tel" required /></label>
          <div className="row"><button className="btn primary" disabled={busy || !name.trim() || !phone.trim()}>{busy ? 'Saving…' : 'Add and select'}</button><button type="button" className="btn" onClick={() => setAdding(false)}>Back</button></div>
        </form>)}
    </div>
  )
}
