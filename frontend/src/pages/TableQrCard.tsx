import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'
import Qr from '../ui/Qr'

type TableQr = { tableId: string; tableName: string; token?: string | null }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const MODES = [['OFF', 'Off'], ['APPROVE', 'Guests order, staff accept first'], ['AUTO', 'Guests order, straight to the kitchen']] as const

/** Guests scan the QR on their table, see the menu and send an order. Off until the owner switches it on. */
export default function TableQrCard({ outletId }: { outletId: string }) {
  const [mode, setMode] = useState<string>('OFF'); const [tables, setTables] = useState<TableQr[]>([]); const [err, setErr] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null); const [show, setShow] = useState<TableQr | null>(null)
  const load = useCallback(async () => {
    try { const [m, t] = await Promise.all([api<{ mode: string }>(`/outlets/${outletId}/qr-ordering`), api<TableQr[]>(`/outlets/${outletId}/table-qr`)]); setMode(typeof m?.mode === 'string' ? m.mode : 'OFF'); setTables(Array.isArray(t) ? t : []) } catch (e) { setErr(msg(e)) }
  }, [outletId])
  useEffect(() => { void load() }, [load])
  async function save(m: string) { setErr(null); setNote(null); try { await api(`/outlets/${outletId}/qr-ordering`, { method: 'PUT', body: JSON.stringify({ mode: m }) }); setMode(m); setNote('Saved.') } catch (e) { setErr(msg(e)) } }
  async function code(t: TableQr) {
    if (t.token && !window.confirm('A new code replaces the old one. The printed QR on this table will stop working. Continue?')) return
    setErr(null); try { const n = await api<TableQr>(`/tables/${t.tableId}/qr`, { method: 'POST' }); setTables(tables.map((x) => (x.tableId === n.tableId ? n : x))); setShow(n) } catch (e) { setErr(msg(e)) }
  }
  const link = (t: TableQr) => `${window.location.origin}/t/${t.token}`
  return (
    <section className="panel stack" aria-label="Table QR ordering">
      <h3>Table QR ordering</h3>
      <p className="muted">Guests scan the QR on their table, see the menu and send an order. Prices shown are menu prices; the bill is the final amount. Print one QR per table.</p>
      {err && <div role="alert" className="alert">{err}</div>}{note && <p role="status" className="ok">{note}</p>}
      <label>Mode<select value={mode} onChange={(e) => void save(e.target.value)}>{MODES.map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></label>
      <ul className="plain">{tables.map((t) => (
        <li key={t.tableId} className="row between"><span>Table {t.tableName}</span>
          <span className="row">{t.token && <button className="btn" onClick={() => setShow(t)}>Show QR</button>}<button className="btn" onClick={() => void code(t)}>{t.token ? 'New code' : 'Create QR'}</button></span></li>))}
        {tables.length === 0 && <li className="muted">Add tables first.</li>}
      </ul>
      {show?.token && (
        <div className="modal" role="dialog" aria-modal="true" aria-label={`QR for table ${show.tableName}`}><div className="panel stack print-invoice" style={{ textAlign: 'center' }}>
          <h3>Table {show.tableName}</h3><Qr value={link(show)} size={240} label={`QR code for table ${show.tableName}`} /><p>Scan to see the menu and order</p>
          <div className="row no-print"><button className="btn primary" onClick={() => window.print()}>Print</button><button className="btn" onClick={() => setShow(null)}>Close</button></div>
        </div></div>)}
    </section>
  )
}
