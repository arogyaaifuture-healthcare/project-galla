import { useEffect, useState } from 'react'
import Pagination from '../components/Pagination'
import { api, ApiError } from '../lib/api'
import { when } from '../lib/format'

type Row = { id: number; at: string; actor: string; actorType: string; action: string; entityType: string }
const label = (value: string) => value.toLowerCase().replace(/[_-]/g, ' ').replace(/^./, (c) => c.toUpperCase())
const actor = (row: Row) => row.actor || (row.actorType === 'SYSTEM' ? 'System' : '—')
const PAGE_SIZE = 10

export default function ActivityPage() {
  const [rows, setRows] = useState<Row[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [attempt, setAttempt] = useState(0)
  const [search, setSearch] = useState('')
  const [entity, setEntity] = useState('')
  const [page, setPage] = useState(1)

  useEffect(() => {
    let active = true
    setError(null)
    api<Row[]>('/audit?limit=100').then((result) => { if (active) setRows(result) })
      .catch((e) => { if (active) setError(e instanceof ApiError ? e.message : 'Could not load activity.') })
    return () => { active = false }
  }, [attempt])

  const entities = [...new Set((rows ?? []).map((row) => row.entityType).filter(Boolean))].sort()
  const term = search.trim().toLowerCase()
  const filtered = (rows ?? []).filter((row) => (!entity || row.entityType === entity) &&
    (!term || [actor(row), row.action, label(row.action), row.entityType, label(row.entityType)].some((value) => value.toLowerCase().includes(term))))
  const currentPage = Math.min(page, Math.max(1, Math.ceil(filtered.length / PAGE_SIZE)))
  const visible = filtered.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE)

  return <section className="panel stack workspace-surface activity-page">
    <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">📜</span>
      <div><p className="workspace-eyebrow">RESTAURANT ACTIVITY</p><h2>Activity</h2><p>Review recent actions across your restaurant.</p></div>
    </header>
    {rows && <div className="activity-stats" aria-label="Activity summary">
      <div className="workspace-card"><span>Recent events</span><strong>{rows.length}</strong><small>Latest 100 events</small></div>
      <div className="workspace-card"><span>Action types</span><strong>{new Set(rows.map((row) => row.action)).size}</strong><small>In the loaded events</small></div>
      <div className="workspace-card"><span>System events</span><strong>{rows.filter((row) => row.actorType === 'SYSTEM').length}</strong><small>In the loaded events</small></div>
    </div>}
    <section className="workspace-card activity-log" aria-label="Activity log">
      <div className="activity-log-heading"><div><p className="workspace-eyebrow">AUDIT TRAIL</p><h3>Recent activity</h3></div><span className="workspace-badge">Latest 100 events</span></div>
      <p className="activity-helper">Search and filter the latest events. Older events are not included in this view.</p>
      <div className="activity-filters">
        <label>Search activity<input type="search" value={search} onChange={(e) => { setSearch(e.target.value); setPage(1) }} placeholder="Search action, person or area" /></label>
        <label>Area<select value={entity} onChange={(e) => { setEntity(e.target.value); setPage(1) }}><option value="">All areas</option>{entities.map((value) => <option key={value} value={value}>{label(value)}</option>)}</select></label>
      </div>
      {error && <div role="alert" className="alert">{error} <button type="button" className="btn" onClick={() => setAttempt((n) => n + 1)}>Retry</button></div>}
      {!rows && !error && <p role="status">Loading activity…</p>}
      {rows && (filtered.length === 0 ? <div className="activity-empty"><strong>{rows.length ? 'No matching activity' : 'Nothing has happened yet.'}</strong><p>{rows.length ? 'Try another search or area.' : 'Recent actions will appear here.'}</p></div> : <>
        <div className="activity-table-wrap" role="region" aria-label="Activity table" tabIndex={0}>
          <table className="tbl activity-table"><thead><tr><th scope="col">When</th><th scope="col">Who</th><th scope="col">What</th><th scope="col">Area</th></tr></thead>
            <tbody>{visible.map((row) => <tr key={row.id}><td>{when(row.at)}</td><td>{actor(row)}</td><td><strong>{label(row.action)}</strong></td><td><span className="workspace-badge">{label(row.entityType)}</span></td></tr>)}</tbody>
          </table>
        </div>
        <Pagination page={currentPage} pageSize={PAGE_SIZE} totalItems={filtered.length} label="Activity" onPageChange={setPage} />
      </>)}
    </section>
  </section>
}
