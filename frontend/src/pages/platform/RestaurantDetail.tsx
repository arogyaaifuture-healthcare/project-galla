import { useCallback, useEffect, useState } from 'react'
import { api } from '../../lib/api'
import { day, when } from '../../lib/format'
import { msg } from '../HelpPage'

type Detail = { id: string; name: string; status: string; contactName: string; contactEmail: string; contactPhone?: string; createdAt: string; deactivatedReason?: string | null
  subscription?: { plan: string; cycle: string; effectiveStatus: string; trialEndsAt: string | null; periodEnd: string | null; graceDays: number | null; cancelAtPeriodEnd: boolean }
  usage?: { usersActive: number; maxUsers: number; outlets: number; maxOutlets: number }; outlets: { name: string }[] }
type Member = { id: string; name: string; email: string; role: string; status: string; lastLoginAt: string | null }
type PlanOpt = { id: string; name: string; active: boolean }
const ACTIONS = [['extend-trial', 'Extend trial'], ['grace', 'Set grace days'], ['change-plan', 'Change plan'], ['cancel', 'Cancel subscription'], ['restart', 'Restart subscription'], ['suspend', 'Suspend restaurant'], ['reactivate', 'Reactivate restaurant']] as const

/** One restaurant: contact, plan and usage, staff (disable / enable / reset password) and subscription actions. Every action needs a reason and is audited. */
export default function RestaurantDetail({ id, onBack }: { id: string; onBack: () => void }) {
  const [d, setD] = useState<Detail | null>(null); const [users, setUsers] = useState<Member[]>([]); const [plans, setPlans] = useState<PlanOpt[]>([])
  const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [action, setAction] = useState<string>('extend-trial'); const [temp, setTemp] = useState<string | null>(null)
  const load = useCallback(async () => {
    try { const [a, u] = await Promise.all([api<Detail>(`/platform/tenants/${id}`), api<Member[]>(`/platform/tenants/${id}/users`)]); setD(a); setUsers(u); setError(null) } catch (e) { setError(msg(e)) }
  }, [id])
  useEffect(() => { void load(); api<PlanOpt[]>('/platform/plans').then((p) => setPlans(p.filter((x) => x.active))).catch(() => undefined) }, [load])
  async function run(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); const reason = String(f.get('reason')).trim(); setError(null); setOk(null)
    let body: Record<string, unknown> = { reason }; let path = action
    if (action === 'extend-trial' || action === 'grace') body = { reason, days: Number(f.get('days')) }
    if (action === 'change-plan') { body = { reason, planId: f.get('planId'), immediate: f.get('immediate') === 'on' }; path = 'subscription/change-plan' }
    if (action === 'grace') path = 'subscription/grace'
    if (action === 'cancel' || action === 'restart') path = 'subscription/' + action
    try { await api(`/platform/tenants/${id}/${path}`, { method: 'POST', body: JSON.stringify(body) }); setOk('Done.'); await load() } catch (err) { setError(msg(err)) }
  }
  async function userAct(m: Member, what: 'disable' | 'enable' | 'reset-password') {
    const reason = window.prompt(`Reason to ${what.replace('-', ' ')} for ${m.email}:`); if (!reason) return; setError(null); setOk(null); setTemp(null)
    try { const r = await api<{ temporaryPassword?: string } | undefined>(`/platform/tenants/${id}/users/${m.id}/${what}`, { method: 'POST', body: JSON.stringify({ reason }) }); if (r?.temporaryPassword) setTemp(r.temporaryPassword); setOk('Done.'); await load() } catch (err) { setError(msg(err)) }
  }
  if (!d) return error ? <div role="alert" className="alert">{error}</div> : <p role="status">Loading…</p>
  const s = d.subscription
  return (
    <section className="panel stack" aria-label={'Manage ' + d.name}><button className="link" onClick={onBack}>← All restaurants</button><h2>{d.name}</h2>
      {error && <div role="alert" className="alert">{error}</div>}{ok && <div role="status" className="ok">{ok}</div>}
      {temp && <div role="status" className="banner warn"><strong>Temporary password (shown once):</strong><pre className="codes">{temp}</pre></div>}
      <p>{d.contactName} · {d.contactEmail}{d.contactPhone ? ' · ' + d.contactPhone : ''} · since {day(d.createdAt)}{d.status === 'SUSPENDED' && <strong> · Suspended{d.deactivatedReason ? ': ' + d.deactivatedReason : ''}</strong>}</p>
      {s && <p>Plan <strong>{s.plan}</strong> ({s.cycle.toLowerCase()}) · {s.effectiveStatus.toLowerCase().replace('_', ' ')} · trial ends {day(s.trialEndsAt)} · period ends {day(s.periodEnd)} · grace {s.graceDays ?? 'default'} days{s.cancelAtPeriodEnd ? ' · cancels at period end' : ''}</p>}
      {d.usage && <p>Users {d.usage.usersActive} of {d.usage.maxUsers} · Outlets {d.usage.outlets} of {d.usage.maxOutlets} ({d.outlets.map((o) => o.name).join(', ')})</p>}
      <form className="stack" onSubmit={run} aria-label="Subscription action"><h3>Subscription actions</h3>
        <label>Action<select value={action} onChange={(e) => setAction(e.target.value)}>{ACTIONS.map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select></label>
        {(action === 'extend-trial' || action === 'grace') && <label>Days<input name="days" inputMode="numeric" required defaultValue="7" /></label>}
        {action === 'change-plan' && (<><label>New plan<select name="planId" required>{plans.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}</select></label><label className="check"><input type="checkbox" name="immediate" /> Apply immediately (otherwise at the next renewal)</label></>)}
        <label>Reason (recorded in the audit log)<input name="reason" required maxLength={300} /></label>
        <button className="btn primary">Apply</button></form>
      <h3>Staff</h3>
      <table className="tbl"><thead><tr><th>Name</th><th>Role</th><th>Status</th><th>Last sign-in</th><th /></tr></thead><tbody>
        {users.map((m) => <tr key={m.id}><td>{m.name}<div className="muted">{m.email}</div></td><td>{m.role}</td><td>{m.status === 'ACTIVE' ? 'Active' : 'Disabled'}</td><td>{m.lastLoginAt ? when(m.lastLoginAt) : 'Never'}</td>
          <td className="actions">{m.status === 'ACTIVE' ? <button className="btn" onClick={() => void userAct(m, 'disable')}>Disable</button> : <button className="btn" onClick={() => void userAct(m, 'enable')}>Enable</button>}
            <button className="btn" onClick={() => void userAct(m, 'reset-password')}>Reset password</button></td></tr>)}</tbody></table>
    </section>)
}
