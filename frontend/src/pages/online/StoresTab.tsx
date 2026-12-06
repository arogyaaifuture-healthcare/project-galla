import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { PLATFORMS, platformLabel, type Account } from './model'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')

/** Platform stores: one row per restaurant listing on Zomato, Swiggy or another platform. Access details go in once and are never shown again. */
export default function StoresTab() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [list, setList] = useState<Account[] | null>(null)
  const [platform, setPlatform] = useState<string>(PLATFORMS[0].code)
  const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)

  const load = useCallback(async () => { try { setList(await api<Account[]>('/integrations/accounts')) } catch (e) { setError(msg(e)) } }, [])
  useEffect(() => { void load(); api<{ id: string }[]>('/outlets').then((l) => setOutlet(l[0]?.id ?? null)).catch(() => undefined) }, [load])

  async function run(fn: () => Promise<unknown>, done: string) {
    setBusy(true); setError(null); setOk(null)
    try { await fn(); setOk(done); await load(); return true } catch (e) { setError(msg(e)); return false } finally { setBusy(false) }
  }
  async function add(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const form = e.currentTarget; const f = new FormData(form)
    const provider = platform === 'other' ? String(f.get('code') ?? '').trim().toLowerCase() : platform
    const secret = String(f.get('webhookSecret') ?? '').trim()
    const saved = await run(() => api('/integrations/accounts', { method: 'POST', body: JSON.stringify({ outletId: outlet, provider, displayName: String(f.get('displayName')).trim(), externalStoreId: String(f.get('storeId')).trim(), credentials: String(f.get('credentials')).trim(), ...(secret ? { webhookSecret: secret } : {}) }) }), 'Store added.')
    if (saved) form.reset()
  }
  const patch = (a: Account, body: object, done: string) => run(() => api('/integrations/accounts/' + a.id, { method: 'PATCH', body: JSON.stringify(body) }), done)

  return (
    <section className="panel stack" aria-label="Platform stores">
      <h2>Platform stores</h2>
      <div className="online-note" role="note"><strong>Connection status:</strong> orders cannot flow in from Zomato or Swiggy until the live connection is activated, which needs approval and access details from the platform (or a partner such as an aggregator). You can set up stores and item mapping now, so everything is ready on that day. Until then, enter platform orders by hand as a delivery order.</div>
      {error && <div role="alert" className="alert">{error}</div>}
      {ok && <p role="status">{ok}</p>}
      {!list && !error && <p role="status">Loading…</p>}
      {list && (list.length === 0 ? <p className="muted">No platform stores yet.</p> :
        <table className="grid"><thead><tr><th>Platform</th><th>Name</th><th>Store id</th><th>Status</th><th>Auto-accept</th><th>Taking orders</th><th /></tr></thead>
          <tbody>{list.map((a) => <tr key={a.id}><td>{platformLabel(a.provider)}</td><td>{a.displayName}</td><td>{a.externalStoreId}</td><td>{a.status === 'DISABLED' ? 'Off' : a.status === 'ERROR' ? 'Problem' : 'Set up'}{a.lastError ? <div className="muted">{a.lastError}</div> : null}</td>
            <td><input type="checkbox" aria-label={`Auto-accept for ${a.displayName}`} checked={!!a.autoAccept} disabled={busy} onChange={(e) => void patch(a, { autoAccept: e.target.checked }, e.target.checked ? 'Auto-accept is on.' : 'Auto-accept is off.')} /></td>
            <td><input type="checkbox" aria-label={`Taking orders at ${a.displayName}`} checked={!!a.storeOpen} disabled={busy} onChange={(e) => void patch(a, { storeOpen: e.target.checked }, e.target.checked ? 'Store is taking orders.' : 'Store is paused.')} /></td>
            <td><button className="btn" disabled={busy} onClick={() => void patch(a, { enabled: a.status === 'DISABLED' }, a.status === 'DISABLED' ? 'Store switched on.' : 'Store switched off.')}>{a.status === 'DISABLED' ? 'Switch on' : 'Switch off'}</button></td></tr>)}</tbody></table>)}
      <form onSubmit={(e) => void add(e)} className="inline" aria-label="Add platform store">
        <label>Platform<select value={platform} onChange={(e) => setPlatform(e.target.value)}>{PLATFORMS.map((p) => <option key={p.code} value={p.code}>{p.label}</option>)}<option value="other">Other platform or partner</option></select></label>
        {platform === 'other' && <label>Platform code<input name="code" required pattern="[a-z][a-z0-9_]{1,30}" title="Lower-case letters, digits and underscores" placeholder="e.g. petpooja_hub" /></label>}
        <label>Name<input name="displayName" required maxLength={80} placeholder="e.g. Zomato - Indiranagar" /></label>
        <label>Store id on the platform<input name="storeId" required maxLength={80} /></label>
        <label>Access details<input name="credentials" type="password" required maxLength={4000} autoComplete="off" placeholder="Stored encrypted, never shown again" /></label>
        <label>Webhook secret (optional)<input name="webhookSecret" type="password" maxLength={500} autoComplete="off" /></label>
        <button className="btn primary" disabled={busy || !outlet}>Add store</button>
      </form>
    </section>
  )
}
