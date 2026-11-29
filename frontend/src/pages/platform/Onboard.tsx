import { useEffect, useState } from 'react'
import { api } from '../../lib/api'
import { msg } from '../HelpPage'

type PlanOpt = { id: string; name: string; active: boolean }
type Result = { tenantId: string; ownerEmail: string; temporaryPassword: string; trialEndsAt: string }

/** Creates a restaurant and its owner. The temporary password is shown once here (and emailed); the owner must change it at first sign-in. */
export default function Onboard({ onDone, onCancel }: { onDone: () => void; onCancel: () => void }) {
  const [plans, setPlans] = useState<PlanOpt[]>([]); const [error, setError] = useState<string | null>(null); const [res, setRes] = useState<Result | null>(null); const [busy, setBusy] = useState(false)
  useEffect(() => { api<PlanOpt[]>('/platform/plans').then((p) => setPlans(p.filter((x) => x.active))).catch((e) => setError(msg(e))) }, [])
  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); setError(null); setBusy(true)
    const v = (k: string) => { const x = String(f.get(k) ?? '').trim(); return x === '' ? undefined : x }
    try { setRes(await api<Result>('/platform/tenants', { method: 'POST', body: JSON.stringify({ restaurantName: v('restaurantName'), ownerName: v('ownerName'), ownerEmail: v('ownerEmail'), ownerPhone: v('ownerPhone'), planId: v('planId'), outletName: v('outletName') }) })) }
    catch (err) { setError(msg(err)) } finally { setBusy(false) }
  }
  if (res) return (
    <section className="panel stack" aria-label="Restaurant created"><h2>Restaurant created</h2>
      <div role="status" className="banner warn"><strong>Copy this temporary password now — it is not shown again.</strong>
        <p>Owner: {res.ownerEmail}</p><pre className="codes" aria-label="Temporary password">{res.temporaryPassword}</pre>
        <p>The owner must choose a new password at first sign-in. A welcome email has also been queued.</p></div>
      <button className="btn primary" onClick={onDone}>Done</button></section>)
  return (
    <form className="panel stack" onSubmit={submit} aria-label="Onboard a restaurant"><h2>Onboard restaurant</h2>
      {error && <div role="alert" className="alert">{error}</div>}
      <label>Restaurant name<input name="restaurantName" required maxLength={120} /></label>
      <label>Owner name<input name="ownerName" required maxLength={120} /></label>
      <label>Owner email<input name="ownerEmail" type="email" required /></label>
      <label>Owner phone (optional)<input name="ownerPhone" inputMode="tel" /></label>
      <label>First outlet name (optional)<input name="outletName" maxLength={120} /></label>
      <label>Plan<select name="planId" defaultValue=""><option value="">Default plan</option>{plans.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}</select></label>
      <div className="inline"><button className="btn primary" disabled={busy}>Create restaurant</button><button type="button" className="btn" onClick={onCancel}>Cancel</button></div>
    </form>)
}
