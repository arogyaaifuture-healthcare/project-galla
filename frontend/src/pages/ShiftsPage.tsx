import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'
import { rupees, when } from '../lib/format'

type Totals = { openingFloat: string; cashPayments: string; cashTips: string; cashSettlements: string; payIns: string; cashRefunds: string; payOuts: string; drops: string }
type Movement = { id: string; kind: 'PAY_IN' | 'PAY_OUT' | 'DROP'; amount: string; reasonCode: string; note?: string | null; createdBy: string; createdAt: string }
type Shift = { id: string; cashierId: string; cashierName: string; status: 'OPEN' | 'CLOSED'; openedAt: string; closedAt?: string | null; openingFloat: string; countedCash?: string | null; expectedCash?: string | null; variance?: string | null
  handoverTo?: string | null; closedBy?: string | null; note?: string | null; totals: Totals; byMethod: { method: string; count: number; amount: string }[]; movements: Movement[] }
type Summary = { id: string; cashierName: string; status: 'OPEN' | 'CLOSED'; openedAt: string; closedAt?: string | null; openingFloat: string; countedCash?: string | null; expectedCash?: string | null; variance?: string | null }
type Reason = { code: string; label: string; active: boolean }
type Member = { id: string; name: string; status: string }

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
const KIND = { PAY_IN: 'Cash in', PAY_OUT: 'Cash out', DROP: 'Moved to safe' } as const
const diffText = (v: string) => (Number(v) === 0 ? 'No difference' : Number(v) < 0 ? `Short by ${rupees(String(Math.abs(Number(v))))}` : `Over by ${rupees(v)}`)

/** Screen S21: open a shift with the cash in the drawer, record cash in and out, and count the drawer at the end. The cashier counts first and then sees the difference. */
export default function ShiftsPage({ userId, canSeeAll }: { userId: string; canSeeAll: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [mine, setMine] = useState<Shift | null | undefined>(undefined)
  const [shown, setShown] = useState<Shift | null>(null)
  const [list, setList] = useState<Summary[]>([])
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const load = useCallback(async (o: string) => {
    try {
      const cur = await api<Shift | undefined>('/shifts/current?outletId=' + o)
      setMine(cur ?? null)
      setList(await api<Summary[]>('/shifts?outletId=' + o))
      setError(null)
    } catch (e) { setError(msg(e)) }
  }, [])
  useEffect(() => { void api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) { setOutlet(l[0].id); return load(l[0].id) } }).catch((e) => setError(msg(e))) }, [load])

  async function act<T>(f: () => Promise<T>): Promise<T | undefined> {
    setBusy(true); setError(null)
    try { return await f() } catch (e) { setError(msg(e)); return undefined } finally { setBusy(false) }
  }
  async function openShift(float_: string) {
    if (!outlet) return
    const s = await act(() => api<Shift>('/shifts', { method: 'POST', body: JSON.stringify({ outletId: outlet, openingFloat: float_.trim() || '0' }) }))
    if (s) { setMine(s); await load(outlet) }
  }
  async function reload(id: string, opened: boolean) {
    const s = await api<Shift>('/shifts/' + id)
    if (opened) setShown(s)
    else if (s.status === 'OPEN') setMine(s)
    else { setMine(null); setShown(s) }   // just closed: keep showing the result
    if (outlet) await load(outlet)
    return s
  }
  async function pick(id: string) { const s = await act(() => api<Shift>('/shifts/' + id)); if (s) setShown(s) }

  if (!outlet && !error) return <p role="status">Loading…</p>
  return (
    <section className="stack" aria-label="Shifts and cash">
      <h2>Shifts and cash</h2>
      {error && <div role="alert" className="alert">{error}</div>}
      {mine === null && <OpenForm busy={busy} onOpen={openShift} />}
      {mine && <ShiftCard shift={mine} mineId={userId} manager={canSeeAll} onChanged={(id) => act(() => reload(id, false))} />}
      {shown && shown.id !== mine?.id && <div className="stack"><h3>Selected shift</h3><ShiftCard shift={shown} mineId={userId} manager={canSeeAll} onChanged={(id) => act(() => reload(id, true))} /></div>}
      <section className="panel stack" aria-label="Today's shifts">
        <h3>{canSeeAll ? "Today's shifts" : 'Your shifts today'}</h3>
        {list.length === 0 ? <p className="muted">No shift has been opened today.</p> : (
          <ul className="plain">{list.map((s) => (
            <li key={s.id} className="row wrap">
              <strong>{s.cashierName}</strong> <span className="muted">{when(s.openedAt)}{s.closedAt ? ` to ${when(s.closedAt)}` : ' · open'}</span>
              {s.variance != null && <span className={Number(s.variance) === 0 ? 'ok' : 'alert'}>{diffText(s.variance)}</span>}
              <button className="btn" type="button" onClick={() => void pick(s.id)}>Details</button>
            </li>))}</ul>)}
      </section>
    </section>)
}

function OpenForm({ busy, onOpen }: { busy: boolean; onOpen: (float_: string) => void }) {
  const [f, setF] = useState('')
  return (
    <form className="panel stack" aria-label="Open shift" onSubmit={(e: FormEvent) => { e.preventDefault(); onOpen(f) }}>
      <h3>Open your shift</h3>
      <p className="muted">No shift is open. Count the cash in the drawer and enter it to start taking payments.</p>
      <label>Cash in the drawer now (₹)<input value={f} onChange={(e) => setF(e.target.value)} inputMode="decimal" placeholder="0" /></label>
      <button className="btn primary" disabled={busy}>{busy ? 'Opening…' : 'Open shift'}</button>
    </form>)
}

function ShiftCard({ shift, mineId, manager, onChanged }: { shift: Shift; mineId: string; manager: boolean; onChanged: (id: string) => Promise<unknown> }) {
  const open = shift.status === 'OPEN'
  const canAct = open && (shift.cashierId === mineId || manager)
  const [reasons, setReasons] = useState<Reason[]>([])
  const [staff, setStaff] = useState<Member[]>([])
  const [kind, setKind] = useState<'PAY_IN' | 'PAY_OUT' | 'DROP'>('PAY_OUT')
  const [amount, setAmount] = useState(''); const [reason, setReason] = useState(''); const [note, setNote] = useState('')
  const [counted, setCounted] = useState(''); const [closeNote, setCloseNote] = useState(''); const [handover, setHandover] = useState('')
  const [needNote, setNeedNote] = useState(false)
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  useEffect(() => {
    if (!canAct) return
    void api<Reason[]>('/reason-codes?kind=CASH_MOVEMENT').then((r) => { const a = r.filter((x) => x.active); setReasons(a); setReason((cur) => cur || a[0]?.code || '') }).catch(() => undefined)
    if (manager) void api<Member[]>('/users').then((m) => setStaff(m.filter((x) => x.status === 'ACTIVE' && x.id !== shift.cashierId))).catch(() => undefined)
  }, [canAct, manager, shift.cashierId])

  async function move(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null)
    try { await api('/shifts/' + shift.id + '/movements', { method: 'POST', body: JSON.stringify({ kind, amount: amount.trim(), reasonCode: reason, note: note.trim() || undefined }) }); setAmount(''); setNote(''); await onChanged(shift.id) }
    catch (err) { setError(msg(err)) } finally { setBusy(false) }
  }
  async function close(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null)
    try {
      await api('/shifts/' + shift.id + '/close', { method: 'POST', body: JSON.stringify({ countedCash: counted.trim(), note: closeNote.trim() || undefined, handoverTo: handover || undefined }) })
      setCounted(''); setCloseNote(''); setNeedNote(false); await onChanged(shift.id)
    } catch (err) { if (err instanceof ApiError && err.code === 'SHIFT_NOTE_REQUIRED') setNeedNote(true); setError(msg(err)) } finally { setBusy(false) }
  }

  const t = shift.totals
  return (
    <article className="panel stack" aria-label={`Shift of ${shift.cashierName}`}>
      <h3>{shift.cashierName} <span className="muted">· {open ? `open since ${when(shift.openedAt)}` : `closed ${shift.closedAt ? when(shift.closedAt) : ''}`}</span></h3>
      {error && <div role="alert" className="alert">{error}</div>}
      <dl className="totals">
        <div><dt>Cash at start</dt><dd>{rupees(t.openingFloat)}</dd></div>
        <div><dt>Cash payments</dt><dd>{rupees(t.cashPayments)}</dd></div>
        {Number(t.cashTips) > 0 && <div><dt>Cash tips</dt><dd>{rupees(t.cashTips)}</dd></div>}
        {Number(t.cashSettlements) > 0 && <div><dt>Dues paid in cash</dt><dd>{rupees(t.cashSettlements)}</dd></div>}
        {Number(t.payIns) > 0 && <div><dt>Cash in</dt><dd>{rupees(t.payIns)}</dd></div>}
        {Number(t.cashRefunds) > 0 && <div><dt>Cash refunds</dt><dd>−{rupees(t.cashRefunds)}</dd></div>}
        {Number(t.payOuts) > 0 && <div><dt>Cash out</dt><dd>−{rupees(t.payOuts)}</dd></div>}
        {Number(t.drops) > 0 && <div><dt>Moved to safe</dt><dd>−{rupees(t.drops)}</dd></div>}
        {shift.expectedCash != null && <div className="grand"><dt>Should be in the drawer</dt><dd>{rupees(shift.expectedCash)}</dd></div>}
      </dl>
      {shift.byMethod.length > 0 && <p className="muted">Taken this shift: {shift.byMethod.map((m) => `${m.method === 'CASH' ? 'Cash' : m.method === 'CARD' ? 'Card' : m.method === 'UPI' ? 'UPI' : 'Other'} ${rupees(m.amount)} (${m.count})`).join(' · ')}</p>}
      {shift.movements.length > 0 && <ul className="plain" aria-label="Cash in and out">{shift.movements.map((m) => <li key={m.id}>{KIND[m.kind]} {rupees(m.amount)} · {m.reasonCode.replace(/_/g, ' ').toLowerCase()}{m.note ? ` · ${m.note}` : ''} <span className="muted">({m.createdBy}, {when(m.createdAt)})</span></li>)}</ul>}
      {!open && shift.countedCash != null && (
        <div role="status" className={Number(shift.variance) === 0 ? 'ok' : 'alert'}>Counted {rupees(shift.countedCash)}. {shift.variance != null && diffText(shift.variance)}.{shift.note ? ` Note: ${shift.note}` : ''}{shift.handoverTo ? ` Handed over to ${shift.handoverTo}.` : ''}</div>)}
      {canAct && (<>
        <form className="stack" aria-label="Cash in or out" onSubmit={move}>
          <h4>Cash in or out of the drawer</h4>
          <div className="seg" role="group" aria-label="Kind">{(['PAY_OUT', 'PAY_IN', 'DROP'] as const).map((k) => <button key={k} type="button" className={kind === k ? 'on' : ''} aria-pressed={kind === k} onClick={() => setKind(k)}>{KIND[k]}</button>)}</div>
          <div className="row wrap">
            <label>Amount (₹)<input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" required /></label>
            <label>Reason<select value={reason} onChange={(e) => setReason(e.target.value)}>{reasons.map((r) => <option key={r.code} value={r.code}>{r.label}</option>)}</select></label>
            <label>Note (optional)<input value={note} onChange={(e) => setNote(e.target.value)} maxLength={200} /></label>
          </div>
          <button className="btn" disabled={busy || !amount.trim() || !reason}>Save</button>
        </form>
        <form className="stack" aria-label="Close shift" onSubmit={close}>
          <h4>Close shift</h4>
          <p className="muted">Count all the cash in the drawer and enter it. The difference is shown after you save.</p>
          <label>Cash counted (₹)<input value={counted} onChange={(e) => setCounted(e.target.value)} inputMode="decimal" required /></label>
          {needNote && <label>Why is the count different?<input value={closeNote} onChange={(e) => setCloseNote(e.target.value)} maxLength={300} required /></label>}
          {manager && staff.length > 0 && <label>Hand over to (optional)<select value={handover} onChange={(e) => setHandover(e.target.value)}><option value="">Nobody</option>{staff.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</select></label>}
          <button className="btn primary" disabled={busy || !counted.trim()}>{busy ? 'Saving…' : 'Close shift'}</button>
        </form>
      </>)}
    </article>)
}
