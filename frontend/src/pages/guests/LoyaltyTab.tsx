import { useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { Table } from '../../components/ui/Table'
import type { CustomerRow, Loyalty } from './types'
import './loyalty.css'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

export default function LoyaltyTab({ canEdit }: { canEdit: boolean }) {
  const [p, setP] = useState<Loyalty | null>(null); const [error, setError] = useState<string | null>(null); const [saved, setSaved] = useState(false); const [busy, setBusy] = useState(false); const [members, setMembers] = useState<CustomerRow[]>([])
  useEffect(() => { api<Loyalty>('/loyalty').then(setP).catch((e) => setError(msg(e))) }, [])
  useEffect(() => { api<CustomerRow[]>('/customers?owing=false').then((l) => setMembers(l.filter((m) => m.points > 0))).catch(() => setMembers([])) }, [])
  async function save(e: FormEvent) {
    e.preventDefault(); if (!p) return
    setBusy(true); setError(null); setSaved(false)
    try { setP(await api<Loyalty>('/loyalty', { method: 'PUT', body: JSON.stringify({ ...p, minRedeemPoints: Number(p.minRedeemPoints), expiryDays: p.expiryDays ? Number(p.expiryDays) : null }) })); setSaved(true) } catch (er) { setError(msg(er)) } finally { setBusy(false) }
  }
  const per = p ? Number(p.spendPerPoint) : 0
  const example = p && p.enabled && per > 0 ? { pts: Math.floor(500 / per), worth: (Math.floor(500 / per) * Number(p.rupeesPerPoint || 0)).toFixed(2) } : null
  if (!p) return error ? <div role="alert" className="alert">{error}</div> : <p>Loading…</p>
  return (
    <div className="stack">
    <form className="stack" onSubmit={save} aria-label="Loyalty points">
      {error && <div role="alert" className="alert">{error}</div>}{saved && <p role="status" className="ok">Saved.</p>}
      <label className="row"><input type="checkbox" checked={p.enabled} disabled={!canEdit} onChange={(e) => setP({ ...p, enabled: e.target.checked })} />Give loyalty points to customers on their bills</label>
      <fieldset className="loy-card"><legend>Earning</legend><div className="loy-grid">
        <label>1 point for every (₹)<input value={p.spendPerPoint} disabled={!canEdit} onChange={(e) => setP({ ...p, spendPerPoint: e.target.value })} inputMode="decimal" /></label>
        <label>Points are counted on<select value={p.earnOn} disabled={!canEdit} onChange={(e) => setP({ ...p, earnOn: e.target.value as Loyalty['earnOn'] })}><option value="GRAND_TOTAL">Bill total (less what was paid in points)</option><option value="TAXABLE_VALUE">Amount before tax, after discount</option></select></label>
        <label>1 point is worth (₹)<input value={p.rupeesPerPoint} disabled={!canEdit} onChange={(e) => setP({ ...p, rupeesPerPoint: e.target.value })} inputMode="decimal" /></label>
      </div></fieldset>
      <fieldset className="loy-card"><legend>Using points</legend><div className="loy-grid">
        <label>Fewest points that can be used at once<input type="number" min={0} value={p.minRedeemPoints} disabled={!canEdit} onChange={(e) => setP({ ...p, minRedeemPoints: Number(e.target.value) })} /></label>
        <label>Points can pay at most (% of a bill)<input value={p.maxRedeemPercent} disabled={!canEdit} onChange={(e) => setP({ ...p, maxRedeemPercent: e.target.value })} inputMode="decimal" /></label>
        <label>Points expire after (days, empty = never)<input type="number" min={30} max={3650} value={p.expiryDays ?? ''} disabled={!canEdit} onChange={(e) => setP({ ...p, expiryDays: e.target.value ? Number(e.target.value) : null })} /></label>
      </div></fieldset>
      {example && <p className="loy-example" role="note">Example: a ₹500 bill earns <strong>{example.pts}</strong> point{example.pts === 1 ? '' : 's'}, worth ₹{example.worth}.</p>}
      <p className="muted">Points are earned when a bill is fully paid and taken back if the bill is voided or refunded. Change these numbers any time; points already earned keep their value.</p>
      {canEdit && <div><button className="btn primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button></div>}
    </form>
      <h3>Customers with points</h3>
      <Table<CustomerRow> rows={members} rowKey={(r) => r.id} pageSize={10} emptyMessage="Nobody has points yet. Points appear after a customer's bill is paid."
        columns={[
          { key: 'name', header: 'Customer', render: (r) => <strong>{r.name}</strong>, sortValue: (r) => r.name.toLowerCase() },
          { key: 'phone', header: 'Phone', render: (r) => r.phone },
          { key: 'points', header: 'Points', numeric: true, render: (r) => <span className="tag info">{r.points}</span>, sortValue: (r) => r.points },
          { key: 'worth', header: 'Worth', numeric: true, render: (r) => `₹${(r.points * Number(p.rupeesPerPoint || 0)).toFixed(2)}`, sortValue: (r) => r.points },
        ]} />
    </div>
  )
}
