import { useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'

/** Manager PIN prompt. Returns a single-use approval token (valid 120 s) to the caller, which sends it as X-Override-Token. */
export default function OverrideDialog({ outletId, reason, onToken, onCancel }: { outletId: string; reason: string; onToken: (token: string) => void; onCancel: () => void }) {
  const [pin, setPin] = useState(''); const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  async function submit(e: FormEvent) {
    e.preventDefault(); setErr(null); setBusy(true)
    try { const r = await api<{ overrideToken: string }>('/auth/override', { method: 'POST', body: JSON.stringify({ outletId, pin }) }); onToken(r.overrideToken) }
    catch (x) { setErr(x instanceof ApiError ? x.message : 'Could not check the PIN'); setPin('') } finally { setBusy(false) }
  }
  return (
    <div className="modal" role="dialog" aria-modal="true" aria-labelledby="ov-title">
      <form className="panel stack" onSubmit={submit}>
        <h3 id="ov-title">Manager approval needed</h3>
        <p className="muted">{reason}</p>
        {err && <div role="alert" className="alert">{err}</div>}
        <label>Manager PIN<input value={pin} onChange={(e) => setPin(e.target.value.replace(/\D/g, '').slice(0, 6))} inputMode="numeric" autoComplete="off" type="password" autoFocus required minLength={4} /></label>
        <div className="row"><button className="btn primary" disabled={busy || pin.length < 4}>{busy ? 'Checking…' : 'Approve'}</button><button type="button" className="btn" onClick={onCancel}>Cancel</button></div>
      </form>
    </div>
  )
}
