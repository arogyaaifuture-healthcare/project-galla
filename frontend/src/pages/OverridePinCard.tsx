import { useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'

/** Owners and managers set the PIN that approves cancellations and big discounts at the counter. Stored hashed; never shown again. */
export default function OverridePinCard() {
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null); const [busy, setBusy] = useState(false)
  async function save(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const form = e.currentTarget; const pin = String(new FormData(form).get('pin')); setBusy(true); setMsg(null)
    try { await api('/users/me/pin', { method: 'PUT', body: JSON.stringify({ pin }) }); form.reset(); setMsg({ ok: true, text: 'Approval PIN saved.' }) }
    catch (x) { setMsg({ ok: false, text: x instanceof ApiError ? (x.details[0]?.message ?? x.message) : 'Could not save the PIN.' }) } finally { setBusy(false) }
  }
  return (
    <section className="panel stack" aria-label="Approval PIN"><h2>Approval PIN</h2>
      <p className="muted">When a cashier needs to cancel a sent item or give a big discount, you type this PIN on their screen to approve it.</p>
      <form className="row wrap" onSubmit={save}><label>New PIN (4 to 6 digits)<input name="pin" type="password" inputMode="numeric" pattern="\d{4,6}" required autoComplete="off" /></label><button className="btn primary" disabled={busy}>Save PIN</button></form>
      {msg && <div role={msg.ok ? 'status' : 'alert'} className={msg.ok ? 'ok' : 'alert'}>{msg.text}</div>}
    </section>
  )
}
