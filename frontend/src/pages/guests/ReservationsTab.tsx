import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { Table as DataTable } from '../../components/ui/Table'
import type { Reservation } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
type Table = { id: string; name: string; capacity: number; active: boolean }
const LABEL: Record<string, string> = { BOOKED: 'Booked', CONFIRMED: 'Confirmed', SEATED: 'Seated', COMPLETED: 'Done', CANCELLED: 'Cancelled', NO_SHOW: 'Did not come' }
const today = () => { const d = new Date(); return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}` }
const time = (iso: string) => new Date(iso).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' })

export default function ReservationsTab({ outletId }: { outletId: string }) {
  const [date, setDate] = useState(today()); const [rows, setRows] = useState<Reservation[]>([]); const [tables, setTables] = useState<Table[]>([])
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false); const [adding, setAdding] = useState(false)
  const [name, setName] = useState(''); const [phone, setPhone] = useState(''); const [size, setSize] = useState('2'); const [at, setAt] = useState(''); const [mins, setMins] = useState('90'); const [table, setTable] = useState(''); const [notes, setNotes] = useState('')
  const load = useCallback(async () => { try { setRows(await api<Reservation[]>(`/reservations?outletId=${outletId}&date=${date}`)); setError(null) } catch (e) { setError(msg(e)) } }, [outletId, date])
  useEffect(() => { void load() }, [load])
  useEffect(() => { api<Table[]>('/floor/tables?outletId=' + outletId).then((t) => setTables(t.filter((x) => x.active))).catch(() => setTables([])) }, [outletId])

  async function book(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null)
    try {
      await api('/reservations', { method: 'POST', body: JSON.stringify({ outletId, guestName: name.trim(), guestPhone: phone.trim() || undefined, partySize: Number(size), tableId: table || undefined, reservedFor: new Date(at).toISOString(), durationMinutes: Number(mins), notes: notes.trim() || undefined, source: 'STAFF' }) })
      setAdding(false); setName(''); setPhone(''); setNotes(''); await load()
    } catch (er) { setError(msg(er)) } finally { setBusy(false) }
  }
  async function act(r: Reservation, action: string) {
    let reason: string | null = null
    if (action === 'cancel') { reason = window.prompt('Why is this reservation cancelled?'); if (!reason || !reason.trim()) return }
    setBusy(true); setError(null)
    try { await api(`/reservations/${r.id}/${action}`, { method: 'POST', body: JSON.stringify(reason ? { reason: reason.trim() } : undefined) }); await load() } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  return (
    <section className="stack" aria-label="Reservations">
      {error && <div role="alert" className="alert">{error}</div>}
      <div className="row wrap"><label>Day<input type="date" value={date} onChange={(e) => setDate(e.target.value)} /></label><span className="grow" /><button className="btn primary" type="button" onClick={() => setAdding(true)}>+ New reservation</button></div>
      {adding && (
        <form className="panel stack" onSubmit={book} aria-label="New reservation">
          <div className="row wrap"><label>Guest name<input value={name} onChange={(e) => setName(e.target.value)} required maxLength={120} /></label><label>Phone<input value={phone} onChange={(e) => setPhone(e.target.value)} inputMode="tel" /></label><label>People<input type="number" min={1} max={100} value={size} onChange={(e) => setSize(e.target.value)} required /></label></div>
          <div className="row wrap"><label>Date and time<input type="datetime-local" value={at} onChange={(e) => setAt(e.target.value)} required /></label><label>Stays for (minutes)<input type="number" min={15} max={480} value={mins} onChange={(e) => setMins(e.target.value)} /></label>
            <label>Table<select value={table} onChange={(e) => setTable(e.target.value)}><option value="">Decide later</option>{tables.map((t) => <option key={t.id} value={t.id}>{t.name} (seats {t.capacity})</option>)}</select></label></div>
          <label>Notes<input value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={300} /></label>
          <div className="row"><button className="btn primary" disabled={busy || !name.trim() || !at}>{busy ? 'Saving…' : 'Book'}</button><button type="button" className="btn" onClick={() => setAdding(false)}>Cancel</button></div>
        </form>)}
      <DataTable<Reservation> rows={rows} rowKey={(r) => r.id} pageSize={10} emptyMessage="No reservations on this day."
        columns={[
          { key: 'time', header: 'Time', render: (r) => <strong>{time(r.reservedFor)}</strong>, sortValue: (r) => r.reservedFor },
          { key: 'guest', header: 'Guest', render: (r) => <>{r.guestName}{r.guestPhone ? <div className="muted">{r.guestPhone}</div> : null}</>, sortValue: (r) => r.guestName.toLowerCase() },
          { key: 'size', header: 'People', numeric: true, render: (r) => r.partySize, sortValue: (r) => r.partySize },
          { key: 'table', header: 'Table', render: (r) => r.tableName ?? <span className="muted">Not set</span> },
          { key: 'status', header: 'Status', render: (r) => <><span className={`tag ${r.status === 'SEATED' || r.status === 'COMPLETED' ? 'ok' : r.status === 'CANCELLED' || r.status === 'NO_SHOW' ? 'bad' : r.status === 'CONFIRMED' ? 'info' : 'warn'}`}>{LABEL[r.status] ?? r.status}</span>{r.cancelReason ? <div className="muted">{r.cancelReason}</div> : null}</> },
          { key: 'act', header: '', render: (r) => (
            <span className="inline">
              {r.status === 'BOOKED' && <button className="btn small" disabled={busy} onClick={() => void act(r, 'confirm')}>Confirm</button>}
              {(r.status === 'BOOKED' || r.status === 'CONFIRMED') && <><button className="btn small primary" disabled={busy} onClick={() => void act(r, 'seat')}>Seat</button><button className="btn small" disabled={busy} onClick={() => void act(r, 'no-show')}>No-show</button><button className="btn small danger" disabled={busy} onClick={() => void act(r, 'cancel')}>Cancel</button></>}
              {r.status === 'SEATED' && <button className="btn small" disabled={busy} onClick={() => void act(r, 'complete')}>Done</button>}
            </span>) },
        ]} />
    </section>
  )
}
