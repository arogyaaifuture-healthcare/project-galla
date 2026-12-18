import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'

type Stock = { id: string; name: string; baseUnit: string }
type Outlet = { id: string; name: string }
type XRow = { id: string; number: string; status: string; fromOutletId: string; fromOutletName: string; toOutletId: string; toOutletName: string; lines: number; createdAt: string }
type XLine = { stockItemId: string; itemName: string; baseUnit: string; qtySent: string; qtyReceived?: string | null }
type Detail = Omit<XRow, 'lines'> & { note?: string | null; lines: XLine[] }
type Draft = { stockItemId: string; quantity: string }

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const STATUS: Record<string, string> = { DRAFT: 'Not sent yet', IN_TRANSIT: 'On the way', RECEIVED: 'Received', CANCELLED: 'Cancelled' }

/** Move stock between your outlets: send from one, receive at the other. The stock keeps the cost it had when it left. */
export default function TransfersTab({ outlet, stock }: { outlet: string; stock: Stock[] }) {
  const [list, setList] = useState<XRow[]>([]); const [outlets, setOutlets] = useState<Outlet[]>([])
  const [to, setTo] = useState(''); const [note, setNote] = useState(''); const [draft, setDraft] = useState<Draft[]>([{ stockItemId: '', quantity: '' }])
  const [recv, setRecv] = useState<{ d: Detail; arrived: Record<string, string> } | null>(null)
  const [err, setErr] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)

  const load = useCallback(() => api<XRow[]>(`/inventory/transfers?outletId=${outlet}`).then((l) => setList(Array.isArray(l) ? l : [])).catch((e) => setErr(msg(e))), [outlet])
  useEffect(() => {
    void load()
    api<Outlet[]>('/outlets').then((l) => { const o = (Array.isArray(l) ? l : []).filter((x) => x.id !== outlet); setOutlets(o); setTo(o[0]?.id ?? '') }).catch(() => undefined)
  }, [load, outlet])

  const unitOf = (id: string) => stock.find((s) => s.id === id)?.baseUnit ?? 'g'
  const lines = draft.filter((d) => d.stockItemId && Number(d.quantity) > 0)
  async function create(e: FormEvent) {
    e.preventDefault(); setBusy(true); setErr(null); setOk(null)
    try {
      await api('/inventory/transfers', { method: 'POST', body: JSON.stringify({ fromOutletId: outlet, toOutletId: to, note: note || undefined, lines: lines.map((l) => ({ stockItemId: l.stockItemId, quantity: Number(l.quantity), unit: unitOf(l.stockItemId) })) }) })
      setDraft([{ stockItemId: '', quantity: '' }]); setNote(''); setOk('Transfer saved. Press Send when the stock leaves.'); await load()
    } catch (x) { setErr(msg(x)) } finally { setBusy(false) }
  }
  async function act(id: string, what: 'send' | 'cancel', done: string) {
    setBusy(true); setErr(null); setOk(null)
    try { await api(`/inventory/transfers/${id}/${what}`, { method: 'POST', body: '{}' }); setOk(done); await load() } catch (x) { setErr(msg(x)) } finally { setBusy(false) }
  }
  async function openReceive(id: string) {
    setErr(null)
    try { const d = await api<Detail>(`/inventory/transfers/${id}`); setRecv({ d, arrived: Object.fromEntries(d.lines.map((l) => [l.stockItemId, String(+Number(l.qtySent).toFixed(4))])) }) } catch (x) { setErr(msg(x)) }
  }
  async function receive() {
    if (!recv) return
    setBusy(true); setErr(null)
    try {
      const arrived = recv.d.lines.map((l) => ({ stockItemId: l.stockItemId, quantity: Number(recv.arrived[l.stockItemId] || 0), unit: l.baseUnit })).filter((l) => l.quantity > 0)
      await api(`/inventory/transfers/${recv.d.id}/receive`, { method: 'POST', body: JSON.stringify({ arrived }) }); setRecv(null); setOk('Received. The stock is now in this outlet.'); await load()
    } catch (x) { setErr(msg(x)) } finally { setBusy(false) }
  }

  return (
    <div className="stack" aria-label="Transfers">
      {err && <div role="alert" className="alert">{err}</div>}{ok && <p role="status" className="ok">{ok}</p>}
      {outlets.length === 0 ? <p className="muted">Transfers need a second outlet. Add another outlet in Settings first.</p> : (
        <form className="stack" onSubmit={(e) => void create(e)} aria-label="New transfer">
          <h3>Send stock to another outlet</h3>
          <label>Send to<select value={to} onChange={(e) => setTo(e.target.value)}>{outlets.map((o) => <option key={o.id} value={o.id}>{o.name}</option>)}</select></label>
          {draft.map((d, i) => (
            <div className="row wrap" key={i}>
              <select aria-label={`Item ${i + 1}`} value={d.stockItemId} onChange={(e) => setDraft(draft.map((x, j) => (j === i ? { ...x, stockItemId: e.target.value } : x)))}><option value="">Choose an item</option>{stock.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</select>
              <input aria-label={`Quantity ${i + 1}`} type="number" min="0" step="any" placeholder="Quantity" value={d.quantity} onChange={(e) => setDraft(draft.map((x, j) => (j === i ? { ...x, quantity: e.target.value } : x)))} />
              <span className="muted">{d.stockItemId ? unitOf(d.stockItemId) : ''}</span>
              {draft.length > 1 && <button type="button" className="btn" onClick={() => setDraft(draft.filter((_, j) => j !== i))}>Remove</button>}
            </div>))}
          <div className="row wrap"><button type="button" className="btn" onClick={() => setDraft([...draft, { stockItemId: '', quantity: '' }])}>Add another item</button></div>
          <label>Note (optional)<input value={note} maxLength={300} onChange={(e) => setNote(e.target.value)} /></label>
          <div><button className="btn primary" type="submit" disabled={busy || !to || lines.length === 0}>Save transfer</button></div>
        </form>)}
      <h3>Transfers</h3>
      {list.length === 0 ? <p className="muted">No transfers yet.</p> : (
        <table className="table"><thead><tr><th>No.</th><th>From</th><th>To</th><th>Items</th><th>Status</th><th></th></tr></thead><tbody>{list.map((t) => (
          <tr key={t.id}><td>{t.number}</td><td>{t.fromOutletName}</td><td>{t.toOutletName}</td><td>{t.lines}</td><td>{STATUS[t.status] ?? t.status}</td>
            <td className="row wrap">
              {t.status === 'DRAFT' && t.fromOutletId === outlet && <button className="btn" disabled={busy} onClick={() => void act(t.id, 'send', 'Sent. The stock has left this outlet.')}>Send {t.number}</button>}
              {t.status === 'IN_TRANSIT' && <button className="btn" disabled={busy} onClick={() => void openReceive(t.id)}>Receive {t.number}</button>}
              {(t.status === 'DRAFT' || t.status === 'IN_TRANSIT') && <button className="btn" disabled={busy} onClick={() => void act(t.id, 'cancel', 'Cancelled.')}>Cancel {t.number}</button>}
            </td></tr>))}</tbody></table>)}
      {recv && (
        <div className="modal" role="dialog" aria-modal="true" aria-label="Receive transfer"><div className="panel stack">
          <h3>Receive {recv.d.number}</h3><p className="muted">Change a quantity if less arrived. The difference shows on the transfer.</p>
          {recv.d.lines.map((l) => <label key={l.stockItemId}>{l.itemName} (sent {+Number(l.qtySent).toFixed(4)} {l.baseUnit})<input type="number" min="0" step="any" value={recv.arrived[l.stockItemId] ?? ''} onChange={(e) => setRecv({ ...recv, arrived: { ...recv.arrived, [l.stockItemId]: e.target.value } })} /></label>)}
          <div className="row"><button className="btn primary" disabled={busy} onClick={() => void receive()}>Confirm received</button><button className="btn" onClick={() => setRecv(null)}>Close</button></div>
        </div></div>)}
    </div>)
}
