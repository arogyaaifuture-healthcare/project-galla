import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { when } from '../lib/format'
type Grant = { id: string; expiresAt: string; createdAt: string; grantedByName: string }
const HOURS: [number, string][] = [[1, '1 hour'], [4, '4 hours'], [24, '1 day'], [72, '3 days'], [168, '7 days']]
/** Owner-only: lets Galla support look at the account (read-only) for a limited time, and stop it at any moment. */
export default function SupportAccessCard() {
  const [grants, setGrants] = useState<Grant[]>([]); const [hours, setHours] = useState(24); const [error, setError] = useState<string | null>(null)
  const load = useCallback(() => { api<Grant[]>('/support-access').then((l) => setGrants(Array.isArray(l) ? l : [])).catch((e) => setError(e instanceof ApiError ? e.message : 'Could not load.')) }, [])
  useEffect(() => { load() }, [load])
  async function allow() { setError(null); try { await api('/support-access', { method: 'POST', body: JSON.stringify({ hours }) }); load() } catch (e) { setError(e instanceof ApiError ? e.message : 'Could not save.') } }
  async function stop(id: string) { setError(null); try { await api('/support-access/' + id, { method: 'DELETE' }); load() } catch (e) { setError(e instanceof ApiError ? e.message : 'Could not stop.') } }
  return (
    <section className="panel stack"><h2>Help from Galla support</h2>
      <p className="muted">If you need help, you can let our support team look at your account for a limited time. They can only view (never change) your staff, outlets and activity, and you will see every look in your Activity log.</p>
      {error && <div role="alert" className="alert">{error}</div>}
      <div className="inline"><label>Allow for<select value={hours} onChange={(e) => setHours(Number(e.target.value))}>{HOURS.map(([h, l]) => <option key={h} value={h}>{l}</option>)}</select></label>
        <button className="btn primary" onClick={() => void allow()}>Allow support access</button></div>
      {grants.length > 0 && (<ul>{grants.map((g) => <li key={g.id}>Support can view until {when(g.expiresAt)} (allowed by {g.grantedByName}) <button className="btn" onClick={() => void stop(g.id)}>Stop now</button></li>)}</ul>)}
    </section>)
}
