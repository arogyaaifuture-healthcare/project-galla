import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import type { Rider } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
type Member = { id: string; name: string; role: string }
const BLANK = { name: '', phone: '', vehicle: '', riderType: 'OWN' as 'OWN' | 'PARTNER', partnerName: '', userId: '' }

export default function RidersTab({ outletId }: { outletId: string }) {
  const [rows, setRows] = useState<Rider[]>([]); const [logins, setLogins] = useState<Member[]>([]); const [f, setF] = useState(BLANK); const [editing, setEditing] = useState<string | null>(null); const [open, setOpen] = useState(false)
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const load = useCallback(async () => { try { setRows(await api<Rider[]>('/riders?outletId=' + outletId)); setError(null) } catch (e) { setError(msg(e)) } }, [outletId])
  useEffect(() => { void load(); api<Member[]>('/users').then((u) => setLogins(u.filter((x) => x.role === 'RIDER'))).catch(() => setLogins([])) }, [load])
  const body = (r?: Rider, over: object = {}) => JSON.stringify({ outletId, name: (r?.name ?? f.name).trim(), phone: (r?.phone ?? f.phone).trim(), vehicle: (r ? r.vehicle : f.vehicle)?.trim() || undefined, riderType: r?.riderType ?? f.riderType, partnerName: (r ? r.partnerName : f.partnerName)?.trim() || undefined, userId: r ? r.userId : f.userId || undefined, active: r?.active, ...over })
  async function save(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null)
    try { await api(editing ? '/riders/' + editing : '/riders', { method: editing ? 'PUT' : 'POST', body: body() }); setOpen(false); setEditing(null); setF(BLANK); await load() } catch (er) { setError(msg(er)) } finally { setBusy(false) }
  }
  async function patch(r: Rider, over: object) { setBusy(true); setError(null); try { await api('/riders/' + r.id, { method: 'PUT', body: body(r, over) }); await load() } catch (e) { setError(msg(e)) } finally { setBusy(false) } }
  const startEdit = (r: Rider) => { setF({ name: r.name, phone: r.phone, vehicle: r.vehicle ?? '', riderType: r.riderType, partnerName: r.partnerName ?? '', userId: r.userId ?? '' }); setEditing(r.id); setOpen(true) }
  return (
    <section className="stack" aria-label="Riders">
      {error && <div role="alert" className="alert">{error}</div>}
      <div><button className="btn primary" type="button" onClick={() => { setF(BLANK); setEditing(null); setOpen(true) }}>Add rider</button></div>
      {open && (
        <form className="panel stack" onSubmit={save} aria-label="Rider form">
          <div className="row wrap"><label>Name<input value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} required maxLength={80} /></label><label>Phone<input value={f.phone} onChange={(e) => setF({ ...f, phone: e.target.value })} required inputMode="tel" /></label><label>Vehicle<input value={f.vehicle} onChange={(e) => setF({ ...f, vehicle: e.target.value })} maxLength={60} /></label></div>
          <div className="row wrap"><label>Type<select value={f.riderType} onChange={(e) => setF({ ...f, riderType: e.target.value as 'OWN' | 'PARTNER' })}><option value="OWN">Our own rider</option><option value="PARTNER">Partner rider</option></select></label>
            {f.riderType === 'PARTNER' ? <label>Partner name<input value={f.partnerName} onChange={(e) => setF({ ...f, partnerName: e.target.value })} required maxLength={80} /></label>
              : <label>Rider login (optional)<select value={f.userId} onChange={(e) => setF({ ...f, userId: e.target.value })}><option value="">No login</option>{logins.map((l) => <option key={l.id} value={l.id}>{l.name}</option>)}</select></label>}</div>
          {f.riderType === 'PARTNER' && <p className="muted">A partner rider does not sign in, so there is no live location; staff move the delivery along.</p>}
          {f.riderType === 'OWN' && logins.length === 0 && <p className="muted">To let a rider share their location, add a staff login with the Rider role under Staff, then pick it here.</p>}
          <div className="row"><button className="btn primary" disabled={busy || !f.name.trim() || !f.phone.trim()}>{busy ? 'Saving…' : 'Save'}</button><button type="button" className="btn" onClick={() => setOpen(false)}>Cancel</button></div>
        </form>)}
      {rows.length === 0 ? <p className="muted">No riders yet.</p> : (
        <table className="table"><thead><tr><th>Name</th><th>Phone</th><th>Type</th><th>Now</th><th /></tr></thead>
          <tbody>{rows.map((r) => <tr key={r.id}><td>{r.name}{!r.active ? ' (not working)' : ''}</td><td>{r.phone}</td><td>{r.riderType === 'PARTNER' ? `Partner: ${r.partnerName ?? ''}` : r.userId ? 'Own, has login' : 'Own'}</td>
            <td>{r.status === 'BUSY' ? 'On a delivery' : r.status === 'OFFLINE' ? 'Off duty' : 'Free'}</td>
            <td className="row"><button className="btn" onClick={() => startEdit(r)} disabled={busy}>Edit</button>
              {r.status !== 'BUSY' && <button className="btn" disabled={busy} onClick={() => void patch(r, { status: r.status === 'OFFLINE' ? 'AVAILABLE' : 'OFFLINE' })}>{r.status === 'OFFLINE' ? 'On duty' : 'Off duty'}</button>}
              {r.status !== 'BUSY' && <button className="btn" disabled={busy} onClick={() => void patch(r, { active: !r.active })}>{r.active ? 'Stop using' : 'Use again'}</button>}</td></tr>)}</tbody></table>)}
    </section>
  )
}
