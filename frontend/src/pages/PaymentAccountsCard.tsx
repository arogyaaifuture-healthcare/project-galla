import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'
import Qr from '../ui/Qr'

type Account = { id: string; label: string; vpa?: string | null; payeeName?: string | null; isDefault: boolean; active: boolean }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')
const previewLink = (a: Account) => `upi://pay?pa=${encodeURIComponent(a.vpa ?? '')}&pn=${encodeURIComponent(a.payeeName ?? a.label)}&am=1.00&cu=INR&tn=PREVIEW`

/** Settings → Payment accounts (plan 21). Everyone can see the list; only the owner adds or changes UPI IDs. Each change is emailed to the owners. */
export default function PaymentAccountsCard({ isOwner }: { isOwner: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [list, setList] = useState<Account[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [ok, setOk] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [editing, setEditing] = useState<string | null>(null)
  const [preview, setPreview] = useState<Account | null>(null)

  const load = useCallback(async (o: string) => { try { setList(await api<Account[]>('/payment-accounts?outletId=' + o)) } catch (e) { setError(msg(e)) } }, [])
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) { setOutlet(l[0].id); return load(l[0].id) } setList([]) }).catch((e) => setError(msg(e))) }, [load])

  async function run(fn: () => Promise<unknown>, done: string) {
    setBusy(true); setError(null); setOk(null)
    try { await fn(); setOk(done); if (outlet) await load(outlet); setEditing(null); return true } catch (e) { setError(msg(e)); return false } finally { setBusy(false) }
  }
  async function add(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const form = e.currentTarget; const f = new FormData(form)
    const saved = await run(() => api('/payment-accounts', { method: 'POST', body: JSON.stringify({ outletId: outlet, label: String(f.get('label')).trim(), vpa: String(f.get('vpa')).trim(), payeeName: String(f.get('payeeName')).trim(), makeDefault: f.get('makeDefault') === 'on' }) }), 'UPI account added. The owners were emailed about the change.')
    if (saved) form.reset()
  }
  async function save(e: FormEvent<HTMLFormElement>, a: Account) {
    e.preventDefault(); const f = new FormData(e.currentTarget)
    await run(() => api('/payment-accounts/' + a.id, { method: 'PUT', body: JSON.stringify({ label: String(f.get('label')).trim(), vpa: String(f.get('vpa')).trim(), payeeName: String(f.get('payeeName')).trim() }) }), 'Saved. The owners were emailed about the change.')
  }

  if (list === null && !error) return <p role="status">Loading…</p>
  return (
    <section className="panel stack" aria-label="Payment accounts"><h2>Payment accounts</h2>
      <p className="muted">Guests scan a QR for the UPI ID you add here, and the money goes straight to your account. You confirm each payment after you see it in your bank or UPI app.</p>
      {error && <div role="alert" className="alert">{error}</div>}
      {ok && <div role="status" className="ok">{ok}</div>}
      {list && list.length === 0 && <p className="muted">No UPI account yet.{isOwner ? ' Add one below.' : ' Ask the owner to add one.'}</p>}
      {list && list.length > 0 && <ul className="plain stack">{list.map((a) => (
        <li key={a.id} className="stack">
          {editing === a.id ? (
            <form className="row wrap" onSubmit={(e) => void save(e, a)} aria-label={`Edit ${a.label}`}>
              <label>Name<input name="label" defaultValue={a.label} required maxLength={40} /></label>
              <label>UPI ID<input name="vpa" defaultValue={a.vpa ?? ''} required /></label>
              <label>Payee name<input name="payeeName" defaultValue={a.payeeName ?? ''} required maxLength={99} /></label>
              <button className="btn primary" disabled={busy}>Save</button><button className="btn" type="button" onClick={() => setEditing(null)}>Cancel</button>
            </form>
          ) : (
            <div className="row wrap between"><span><strong>{a.label}</strong>{a.vpa ? ` · ${a.vpa}` : ''}{a.payeeName ? ` · ${a.payeeName}` : ''}{a.isDefault ? ' · Default' : ''}{a.active ? '' : ' · Off'}</span>
              {isOwner && <span className="row wrap">
                {a.active && a.vpa && <button className="btn" onClick={() => setPreview(preview?.id === a.id ? null : a)}>Preview QR</button>}
                {a.active && <button className="btn" onClick={() => setEditing(a.id)}>Edit</button>}
                {a.active && !a.isDefault && <button className="btn" disabled={busy} onClick={() => void run(() => api(`/payment-accounts/${a.id}/default`, { method: 'POST' }), 'Default account changed.')}>Make default</button>}
                {a.active ? <button className="btn" disabled={busy} onClick={() => void run(() => api('/payment-accounts/' + a.id, { method: 'DELETE' }), 'Account switched off.')}>Switch off</button>
                  : <button className="btn" disabled={busy} onClick={() => void run(() => api('/payment-accounts/' + a.id, { method: 'PUT', body: JSON.stringify({ active: true }) }), 'Account switched on.')}>Switch on</button>}
              </span>}</div>)}
          {preview?.id === a.id && <div className="stack"><Qr value={previewLink(a)} size={180} label="Preview QR" /><p className="muted">PREVIEW — not a payment. The amount is fixed at ₹1.00.</p></div>}
        </li>))}</ul>}
      {isOwner && outlet && (
        <form className="row wrap" onSubmit={(e) => void add(e)} aria-label="Add a UPI account">
          <label>Name<input name="label" required maxLength={40} placeholder="Counter UPI" /></label>
          <label>UPI ID<input name="vpa" required placeholder="shop@bank" autoCapitalize="none" /></label>
          <label>Payee name<input name="payeeName" required maxLength={99} placeholder="As shown in the UPI app" /></label>
          <label className="check"><input type="checkbox" name="makeDefault" /> Make default</label>
          <button className="btn primary" disabled={busy}>Add UPI account</button>
        </form>)}
    </section>)
}
