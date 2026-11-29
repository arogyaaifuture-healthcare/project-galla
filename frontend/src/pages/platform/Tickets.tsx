import { useCallback, useEffect, useState } from 'react'
import { api } from '../../lib/api'
import { when } from '../../lib/format'
import { msg, STATUS_TEXT, type Message, type Ticket } from '../HelpPage'

const STATUSES = ['OPEN', 'IN_PROGRESS', 'WAITING_CUSTOMER', 'RESOLVED', 'CLOSED']
const PRIORITIES = ['', 'URGENT', 'HIGH', 'NORMAL', 'LOW']

/** Support inbox for Galla staff (including view-only SUPPORT role): filter, open, reply to the restaurant or leave an internal note, change status. */
export default function Tickets() {
  const [rows, setRows] = useState<Ticket[] | null>(null); const [status, setStatus] = useState(''); const [priority, setPriority] = useState(''); const [error, setError] = useState<string | null>(null)
  const [open, setOpen] = useState<{ ticket: Ticket; messages: Message[] } | null>(null)
  const load = useCallback(() => {
    const q = new URLSearchParams(); if (status) q.set('status', status); if (priority) q.set('priority', priority)
    return api<Ticket[]>('/platform/tickets' + (q.size ? '?' + q : '')).then((r) => { setRows(r); setError(null) }).catch((e) => setError(msg(e)))
  }, [status, priority])
  useEffect(() => { void load() }, [load])
  async function view(id: string) { setError(null); try { setOpen(await api(`/platform/tickets/${id}`)) } catch (e) { setError(msg(e)) } }
  async function reply(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (!open) return; const f = new FormData(e.currentTarget); const form = e.currentTarget; setError(null)
    try { await api(`/platform/tickets/${open.ticket.id}/reply`, { method: 'POST', body: JSON.stringify({ body: f.get('body'), internal: f.get('internal') === 'on', status: f.get('status') || undefined }) }); form.reset(); await view(open.ticket.id); await load() } catch (err) { setError(msg(err)) }
  }
  async function setStatusTo(s: string) { if (!open) return; setError(null); try { await api(`/platform/tickets/${open.ticket.id}/status`, { method: 'POST', body: JSON.stringify({ status: s }) }); await view(open.ticket.id); await load() } catch (e) { setError(msg(e)) } }
  return (
    <section className="panel stack"><h2>Tickets</h2>
      {error && <div role="alert" className="alert">{error}</div>}
      {open ? (
        <article className="stack" aria-label={'Ticket ' + open.ticket.number}>
          <button className="link" onClick={() => setOpen(null)}>← Inbox</button>
          <h3>{open.ticket.number} · {open.ticket.subject}</h3>
          <p className="muted">{open.ticket.restaurant} · {open.ticket.createdByName} · {open.ticket.priority.toLowerCase()} · {open.ticket.category.toLowerCase()} · {STATUS_TEXT[open.ticket.status] ?? open.ticket.status}</p>
          <p>{open.ticket.description}</p>
          <ul className="thread">{open.messages.map((m) => <li key={m.id} className={m.internal ? 'internal' : ''}><strong>{m.authorName}</strong>{m.internal && <span className="badge"> internal note</span>} <span className="muted">{when(m.createdAt)}</span><div>{m.body}</div></li>)}</ul>
          <label>Status<select value={open.ticket.status} onChange={(e) => void setStatusTo(e.target.value)}>{STATUSES.map((s) => <option key={s} value={s}>{STATUS_TEXT[s]}</option>)}</select></label>
          <form className="stack" onSubmit={reply} aria-label="Reply to ticket"><label>Message<textarea name="body" required rows={3} maxLength={4000} /></label>
            <label className="check"><input type="checkbox" name="internal" /> Internal note (the restaurant will not see it)</label>
            <button className="btn primary">Send</button></form>
        </article>
      ) : (<>
        <div className="inline">
          <label>Status<select value={status} onChange={(e) => setStatus(e.target.value)}><option value="">All</option>{STATUSES.map((s) => <option key={s} value={s}>{STATUS_TEXT[s]}</option>)}</select></label>
          <label>Priority<select value={priority} onChange={(e) => setPriority(e.target.value)}>{PRIORITIES.map((p) => <option key={p} value={p}>{p === '' ? 'All' : p[0] + p.slice(1).toLowerCase()}</option>)}</select></label>
        </div>
        {!rows ? <p role="status">Loading…</p> : rows.length === 0 ? <p className="muted">No tickets match.</p> : (
          <table className="tbl"><thead><tr><th>No.</th><th>Restaurant</th><th>Subject</th><th>Priority</th><th>Status</th><th>Updated</th><th /></tr></thead>
            <tbody>{rows.map((t) => <tr key={t.id}><td>{t.number}</td><td>{t.restaurant}</td><td>{t.subject}</td><td>{t.priority}</td><td>{STATUS_TEXT[t.status] ?? t.status}</td><td>{when(t.updatedAt)}</td><td><button className="btn" onClick={() => void view(t.id)}>Open</button></td></tr>)}</tbody></table>)}
      </>)}
    </section>)
}
