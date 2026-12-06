import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { when } from '../lib/format'

export type Ticket = { id: string; number: string; restaurant?: string; tenantId?: string; subject: string; category: string; priority: string; status: string; assignedTo?: string | null; createdByName?: string; description: string; createdAt: string; updatedAt: string }
export type Message = { id: string; authorType: string; authorName: string; body: string; internal: boolean; createdAt: string }
export const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong.')
export const STATUS_TEXT: Record<string, string> = { OPEN: 'Open', IN_PROGRESS: 'In progress', WAITING_CUSTOMER: 'Waiting for you', RESOLVED: 'Resolved', CLOSED: 'Closed' }
const CATEGORIES = ['GENERAL', 'BILLING', 'SUBSCRIPTION', 'MENU', 'PRINTING', 'DELIVERY', 'BUG', 'OTHER']

/** Restaurant-side help desk: raise a ticket, follow the conversation, close it. Works even when the subscription has ended. */
export default function HelpPage() {
  const [rows, setRows] = useState<Ticket[] | null>(null); const [error, setError] = useState<string | null>(null)
  const [open, setOpen] = useState<{ ticket: Ticket; messages: Message[] } | null>(null)
  const load = useCallback(() => api<Ticket[]>('/tickets').then((r) => { setRows(r); setError(null) }).catch((e) => setError(msg(e))), [])
  useEffect(() => { void load() }, [load])
  async function view(t: Ticket) { setError(null); try { setOpen(await api(`/tickets/${t.id}`)) } catch (e) { setError(msg(e)) } }
  async function create(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); const form = e.currentTarget; setError(null)
    try { await api('/tickets', { method: 'POST', body: JSON.stringify({ subject: f.get('subject'), category: f.get('category'), priority: f.get('priority'), description: f.get('description') }) }); form.reset(); await load() } catch (err) { setError(msg(err)) }
  }
  async function reply(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (!open) return; const f = new FormData(e.currentTarget); const form = e.currentTarget; setError(null)
    try { await api(`/tickets/${open.ticket.id}/messages`, { method: 'POST', body: JSON.stringify({ body: f.get('body') }) }); form.reset(); await view(open.ticket); await load() } catch (err) { setError(msg(err)) }
  }
  async function close() { if (!open) return; setError(null); try { await api(`/tickets/${open.ticket.id}/close`, { method: 'POST' }); await view(open.ticket); await load() } catch (e) { setError(msg(e)) } }
  return (
    <section className="panel stack workspace-surface help-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">❓</span><div><p className="workspace-eyebrow">SUPPORT</p><h2>Help</h2><p>Contact Galla support and follow your tickets.</p></div></header>
      {error && <div role="alert" className="alert">{error}</div>}
      {open ? (
        <article className="stack workspace-card help-conversation" aria-label={'Ticket ' + open.ticket.number}>
          <button className="link" onClick={() => setOpen(null)}>← All tickets</button>
          <h3>{open.ticket.number} · {open.ticket.subject}</h3>
          <p className="muted">{STATUS_TEXT[open.ticket.status] ?? open.ticket.status} · {open.ticket.category.toLowerCase()} · opened {when(open.ticket.createdAt)}</p>
          <p>{open.ticket.description}</p>
          <ul className="thread">{open.messages.map((m) => <li key={m.id}><strong>{m.authorType.startsWith('TENANT') ? m.authorName : 'Galla support'}</strong> <span className="muted">{when(m.createdAt)}</span><div>{m.body}</div></li>)}</ul>
          {open.ticket.status !== 'CLOSED' && (<>
            <form className="stack" onSubmit={reply} aria-label="Reply"><label>Your reply<textarea name="body" required maxLength={4000} rows={3} /></label><button className="btn primary">Send reply</button></form>
            <button className="btn" onClick={() => void close()}>Close this ticket</button></>)}
        </article>
      ) : (<div className="help-layout">
        <form className="stack workspace-card" onSubmit={create} aria-label="Raise a ticket"><div><p className="workspace-eyebrow">CONTACT SUPPORT</p><h3>Raise a ticket</h3></div>
          <label>Subject<input name="subject" required minLength={3} maxLength={150} /></label>
          <label>Topic<select name="category" defaultValue="GENERAL">{CATEGORIES.map((c) => <option key={c} value={c}>{c[0] + c.slice(1).toLowerCase()}</option>)}</select></label>
          <label>How urgent<select name="priority" defaultValue="NORMAL"><option value="LOW">Low</option><option value="NORMAL">Normal</option><option value="HIGH">High</option><option value="URGENT">Urgent</option></select></label>
          <label>What happened?<textarea name="description" required rows={4} maxLength={4000} /></label>
          <button className="btn primary">Send to Galla support</button></form>
        <section className="workspace-card help-tickets"><div><p className="workspace-eyebrow">TICKET HISTORY</p><h3>Your tickets</h3></div>
        {!rows ? <p role="status">Loading…</p> : rows.length === 0 ? <p className="muted">No tickets yet.</p> : (
          <table className="tbl"><thead><tr><th>No.</th><th>Subject</th><th>Status</th><th>Updated</th><th /></tr></thead>
            <tbody>{rows.map((t) => <tr key={t.id}><td>{t.number}</td><td>{t.subject}</td><td>{STATUS_TEXT[t.status] ?? t.status}</td><td>{when(t.updatedAt)}</td><td><button className="btn" onClick={() => void view(t)}>Open</button></td></tr>)}</tbody></table>)}
        </section>
      </div>)}
    </section>)
}
