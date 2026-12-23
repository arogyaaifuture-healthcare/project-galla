import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import { waMeUrl } from '../../lib/whatsapp'
import { Table } from '../../components/ui/Table'

type Row = { id: string; name: string; phone: string; lastVisit: string; visits: number; spend: string }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const csvCell = (v: string | number) => { let s = String(v); if (/^[=+\-@\t\r]/.test(s)) s = "'" + s; return '"' + s.replace(/"/g, '""') + '"' }

/** Guests → Win back: saved customers who have not been back lately. You send each message yourself from WhatsApp, one customer at a time. */
export default function WinBackTab() {
  const [days, setDays] = useState(30); const [rows, setRows] = useState<Row[] | null>(null); const [err, setErr] = useState<string | null>(null)
  const [link, setLink] = useState(''); const [text, setText] = useState('Hi {name}, we miss you at our restaurant! Order directly from us anytime: {link}')
  useEffect(() => { let live = true; api<Row[]>(`/customers/lapsed?days=${days}`).then((r) => { if (live) { setRows(r); setErr(null) } }).catch((e) => { if (live) setErr(msg(e)) }); return () => { live = false } }, [days])
  useEffect(() => {
    api<{ id: string }[]>('/outlets').then(async (l) => {
      const o = l[0]?.id; if (!o) return
      const s = await api<{ slug: string; enabled: boolean }>(`/outlets/${o}/ordering-page`)
      if (s.slug && s.enabled) setLink(`${window.location.origin}/order/${s.slug}`)
    }).catch(() => undefined)
  }, [])
  const fill = (r: Row) => text.replace('{name}', r.name.split(' ')[0]).replace('{link}', link || '').replace(/\s+$/, '')
  function csv() {
    if (!rows) return
    const body = [['Name', 'Phone', 'Last visit', 'Visits', 'Spend'], ...rows.map((r) => [r.name, r.phone, r.lastVisit, r.visits, r.spend])].map((l) => l.map(csvCell).join(',')).join('\n')
    const url = URL.createObjectURL(new Blob(['\ufeff' + body], { type: 'text/csv' })); const a = document.createElement('a'); a.href = url; a.download = `lapsed-customers-${days}-days.csv`; a.click(); URL.revokeObjectURL(url)
  }
  return (
    <section className="stack" aria-label="Win back">
      <p className="muted">Customers you saved at the counter who have not had a paid visit for a while. Message the ones who know you, one at a time, from your own WhatsApp. Galla does not send anything for you.</p>
      {err && <div role="alert" className="alert">{err}</div>}
      <div className="row wrap">
        <label>Not seen for<select value={days} onChange={(e) => setDays(Number(e.target.value))}><option value={30}>30 days</option><option value={60}>60 days</option><option value={90}>90 days</option></select></label>
        <button className="btn" disabled={!rows?.length} onClick={csv}>Download CSV</button>
      </div>
      <label>Your message ({'{name}'} and {'{link}'} are filled in for each customer)<textarea rows={3} maxLength={400} value={text} onChange={(e) => setText(e.target.value)} /></label>
      {!link && text.includes('{link}') && <p className="muted">Turn on your own ordering link (Online orders → Your own link) so {'{link}'} has an address to fill in.</p>}
      {rows === null && !err ? <p role="status" className="muted">Loading…</p> : rows && rows.length === 0 ? <p className="muted">No one to win back right now. Customers appear here once they have been saved on a paid order.</p> :
        rows && <Table rows={rows} rowKey={(r) => r.id} columns={[
          { key: 'name', header: 'Customer', render: (r) => r.name, sortValue: (r) => r.name },
          { key: 'last', header: 'Last visit', render: (r) => r.lastVisit, sortValue: (r) => r.lastVisit },
          { key: 'visits', header: 'Visits', render: (r) => r.visits, sortValue: (r) => r.visits, numeric: true },
          { key: 'spend', header: 'Spent', render: (r) => rupees(r.spend), sortValue: (r) => Number(r.spend), numeric: true },
          { key: 'go', header: '', render: (r) => <a className="btn" target="_blank" rel="noreferrer" href={waMeUrl(r.phone.startsWith('+') ? r.phone : r.phone.length === 10 ? '91' + r.phone : r.phone, fill(r))} aria-label={`WhatsApp ${r.name}`}>WhatsApp</a> },
        ]} />}
    </section>)
}
