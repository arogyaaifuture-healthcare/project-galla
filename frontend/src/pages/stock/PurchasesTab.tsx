import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'

type Stock = { id: string; name: string; purchaseUnit: string }
type Vendor = { id: string; name: string }
type PoLine = { id: string; stockItemId: string; itemName: string; purchaseUnit: string; orderedQty: string; unitPrice: string; receivedQty: string }
type Po = { id: string; number: string; vendorId: string; vendorName: string; status: string; expectedDate?: string | null; notes?: string | null; totalEstimate: string; cancelledReason?: string | null; lines: PoLine[] }
type PoRow = { id: string; number: string; vendorName: string; status: string; expectedDate?: string | null; totalEstimate: string }
type GrnLine = { stockItemId: string; itemName: string; purchaseUnit: string; quantity: string; unitPrice: string; lineAmount: string; priceChangePercent?: string | null; priceAlert: boolean }
type Grn = { id: string; number: string; vendorId: string; vendorName: string; poId?: string | null; poNumber?: string | null; status: string; invoiceNumber?: string | null; invoiceDate?: string | null; dueDate?: string | null; subtotal: string; taxTotal: string; otherCharges: string; roundOff: string; total: string; paid: string; voidReason?: string | null; lines: GrnLine[] }
type GrnRow = { id: string; number: string; vendorName: string; status: string; invoiceNumber?: string | null; total: string; paid: string }
type Invoice = { grnId: string; grnNumber: string; vendorId: string; vendorName: string; invoiceNumber?: string | null; dueDate?: string | null; balance: string; daysOverdue: number }
type VendorDue = { vendorId: string; vendorName: string; balance: string; credits: string; current: string; days1to30: string; days31to60: string; days61plus: string }
type Payables = { asOf: string; totalDue: string; vendors: VendorDue[]; invoices: Invoice[] }
type Payment = { id: string; vendorName: string; paidOn: string; amount: string; allocated: string; method: string; reference?: string | null; voidedAt?: string | null }
type Ret = { id: string; number: string; vendorName: string; reason: string; creditAmount: string }
type Line = { stockItemId: string; quantity: string; unitPrice: string; poLineId?: string }

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const today = () => { const d = new Date(); return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}` }
const send = (method: string, body: unknown = {}) => ({ method, body: JSON.stringify(body) })
const STATUS: Record<string, string> = { DRAFT: 'Draft', SENT: 'Sent', PARTIALLY_RECEIVED: 'Part received', RECEIVED: 'Received', CANCELLED: 'Cancelled', POSTED: 'Posted', VOID: 'Voided' }

/** Buying: orders to vendors, receiving goods, paying vendors, returns. */
export default function PurchasesTab({ outlet, stock, vendors }: { outlet: string; stock: Stock[]; vendors: Vendor[] }) {
  const [sec, setSec] = useState<'orders' | 'receipts' | 'pay' | 'returns'>('orders')
  const [err, setErr] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null)
  const fail = (e: unknown) => { setErr(msg(e)); setNote(null) }
  const ok = (m: string) => { setNote(m); setErr(null) }
  return (
    <div className="stack" aria-label="Buying">
      <nav className="row wrap" aria-label="Buying sections">{([['orders', 'Orders'], ['receipts', 'Goods received'], ['pay', 'Pay vendors'], ['returns', 'Returns']] as const).map(([k, l]) => <button key={k} className={`btn${sec === k ? ' primary' : ''}`} aria-pressed={sec === k} onClick={() => { setSec(k); setErr(null); setNote(null) }}>{l}</button>)}</nav>
      {err && <div role="alert" className="alert">{err}</div>}{note && <p role="status" className="ok">{note}</p>}
      {vendors.length === 0 && <p className="muted">Add a vendor first (Vendors tab), then you can order from them.</p>}
      {sec === 'orders' && <Orders outlet={outlet} stock={stock} vendors={vendors} fail={fail} ok={ok} />}
      {sec === 'receipts' && <Receipts outlet={outlet} stock={stock} vendors={vendors} fail={fail} ok={ok} />}
      {sec === 'pay' && <Pay outlet={outlet} vendors={vendors} fail={fail} ok={ok} />}
      {sec === 'returns' && <Returns outlet={outlet} stock={stock} vendors={vendors} fail={fail} ok={ok} />}
    </div>)
}
type P = { outlet: string; stock: Stock[]; vendors: Vendor[]; fail: (e: unknown) => void; ok: (m: string) => void }

function LinesEditor({ stock, lines, setLines, price = true }: { stock: Stock[]; lines: Line[]; setLines: (l: Line[]) => void; price?: boolean }) {
  const set = (i: number, p: Partial<Line>) => setLines(lines.map((x, j) => (j === i ? { ...x, ...p } : x)))
  return (<div className="stack">
    {lines.map((l, i) => { const s = stock.find((x) => x.id === l.stockItemId); return (
      <div key={i} className="row wrap">
        <select aria-label="Item" value={l.stockItemId} onChange={(e) => set(i, { stockItemId: e.target.value })}>{stock.map((x) => <option key={x.id} value={x.id}>{x.name}</option>)}</select>
        <input aria-label="Quantity" inputMode="decimal" style={{ width: 80 }} placeholder="Qty" value={l.quantity} onChange={(e) => set(i, { quantity: e.target.value })} /> <span className="muted">{s?.purchaseUnit}</span>
        {price && <input aria-label="Price per unit" inputMode="decimal" style={{ width: 90 }} placeholder={`₹ per ${s?.purchaseUnit ?? 'unit'}`} value={l.unitPrice} onChange={(e) => set(i, { unitPrice: e.target.value })} />}
        <button className="btn" aria-label="Remove line" onClick={() => setLines(lines.filter((_, j) => j !== i))}>Remove</button>
      </div>) })}
    <div><button className="btn" onClick={() => stock[0] && setLines([...lines, { stockItemId: stock[0].id, quantity: '', unitPrice: '' }])} disabled={stock.length === 0}>Add item</button></div>
  </div>)
}
const clean = (ls: Line[]) => ls.map((l) => ({ stockItemId: l.stockItemId, quantity: l.quantity, unitPrice: l.unitPrice || '0', ...(l.poLineId ? { poLineId: l.poLineId } : {}) }))
const est = (ls: Line[]) => ls.reduce((n, l) => n + (Number(l.quantity) || 0) * (Number(l.unitPrice) || 0), 0)

function Orders({ outlet, stock, vendors, fail, ok }: P) {
  const [list, setList] = useState<PoRow[]>([]); const [open, setOpen] = useState<Po | null>(null); const [form, setForm] = useState<{ id?: string; vendorId: string; expected: string; lines: Line[] } | null>(null)
  const [cancelling, setCancelling] = useState(false); const [reason, setReason] = useState(''); const [receive, setReceive] = useState<Po | null>(null)
  const load = useCallback(() => api<PoRow[]>(`/purchasing/orders?outletId=${outlet}`).then((l) => setList(Array.isArray(l) ? l : [])).catch(fail), [outlet]) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => { void load() }, [load])
  const act = async (fn: () => Promise<unknown>, done: string) => { try { await fn(); ok(done); setOpen(null); setForm(null); setCancelling(false); setReason(''); void load() } catch (e) { fail(e) } }
  const view = async (id: string) => { try { setOpen(await api<Po>(`/purchasing/orders/${id}`)) } catch (e) { fail(e) } }
  const save = () => form && act(() => api(form.id ? `/purchasing/orders/${form.id}` : '/purchasing/orders', send(form.id ? 'PUT' : 'POST', { outletId: outlet, vendorId: form.vendorId, expectedDate: form.expected || null, lines: clean(form.lines) })), 'Order saved as a draft.')
  if (receive) return <ReceiptForm outlet={outlet} stock={stock} vendors={vendors} fail={fail} ok={ok} fromPo={receive} onDone={() => { setReceive(null); setOpen(null); void load() }} />
  if (form) return (<div className="stack" aria-label="Order form"><h3>{form.id ? 'Change order' : 'New order'}</h3>
    <div className="row wrap"><select aria-label="Vendor" value={form.vendorId} onChange={(e) => setForm({ ...form, vendorId: e.target.value })}>{vendors.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</select>
      <label>Expected on <input type="date" value={form.expected} onChange={(e) => setForm({ ...form, expected: e.target.value })} /></label></div>
    <LinesEditor stock={stock} lines={form.lines} setLines={(lines) => setForm({ ...form, lines })} />
    <p>Estimated total {rupees(est(form.lines).toFixed(2))}</p>
    <div className="row"><button className="btn primary" onClick={save} disabled={!form.vendorId || form.lines.length === 0}>Save draft</button><button className="btn" onClick={() => setForm(null)}>Back</button></div></div>)
  if (open) return (<div className="stack" aria-label="Order"><div className="row between"><h3>{open.number} · {open.vendorName}</h3><button className="btn" onClick={() => setOpen(null)}>Back</button></div>
    <p>{STATUS[open.status] ?? open.status}{open.expectedDate ? ` · expected ${open.expectedDate}` : ''}{open.cancelledReason ? ` · ${open.cancelledReason}` : ''}</p>
    <table className="table"><thead><tr><th>Item</th><th>Ordered</th><th>Price</th><th>Received</th></tr></thead><tbody>{open.lines.map((l) => <tr key={l.id}><td>{l.itemName}</td><td>{+l.orderedQty} {l.purchaseUnit}</td><td>{rupees(l.unitPrice)}</td><td>{+l.receivedQty}</td></tr>)}</tbody></table>
    <p>Total {rupees(open.totalEstimate)}</p>
    {cancelling ? (<div className="row wrap"><input aria-label="Reason" placeholder="Why is it cancelled?" value={reason} onChange={(e) => setReason(e.target.value)} /><button className="btn" disabled={!reason.trim()} onClick={() => act(() => api(`/purchasing/orders/${open.id}/cancel`, send('POST', { reason })), 'Order cancelled.')}>Confirm cancel</button></div>) : (
      <div className="row wrap">
        {open.status === 'DRAFT' && <><button className="btn" onClick={() => setForm({ id: open.id, vendorId: open.vendorId, expected: open.expectedDate ?? '', lines: open.lines.map((l) => ({ stockItemId: l.stockItemId, quantity: String(+l.orderedQty), unitPrice: String(+l.unitPrice) })) })}>Change</button><button className="btn primary" onClick={() => act(() => api(`/purchasing/orders/${open.id}/send`, send('POST')), 'Order marked as sent.')}>Mark as sent</button></>}
        {(open.status === 'SENT' || open.status === 'PARTIALLY_RECEIVED') && <button className="btn primary" onClick={() => setReceive(open)}>Receive goods</button>}
        {['DRAFT', 'SENT', 'PARTIALLY_RECEIVED'].includes(open.status) && <button className="btn" onClick={() => setCancelling(true)}>Cancel order</button>}
      </div>)}</div>)
  return (<div className="stack" aria-label="Orders"><div><button className="btn primary" disabled={vendors.length === 0 || stock.length === 0} onClick={() => setForm({ vendorId: vendors[0]?.id ?? '', expected: '', lines: [{ stockItemId: stock[0]?.id ?? '', quantity: '', unitPrice: '' }] })}>New order</button></div>
    {list.length === 0 ? <p className="muted">No orders yet.</p> : <table className="table"><thead><tr><th>No.</th><th>Vendor</th><th>Status</th><th>Total</th><th></th></tr></thead><tbody>{list.map((o) => <tr key={o.id}><td>{o.number}</td><td>{o.vendorName}</td><td>{STATUS[o.status] ?? o.status}</td><td>{rupees(o.totalEstimate)}</td><td><button className="btn" onClick={() => view(o.id)}>Open</button></td></tr>)}</tbody></table>}</div>)
}

function ReceiptForm({ outlet, stock, vendors, fail, ok, fromPo, onDone }: P & { fromPo?: Po | null; onDone: () => void }) {
  const [vendorId, setVendorId] = useState(fromPo?.vendorId ?? vendors[0]?.id ?? ''); const [invoice, setInvoice] = useState(''); const [invDate, setInvDate] = useState(today()); const [due, setDue] = useState('')
  const [tax, setTax] = useState(''); const [other, setOther] = useState(''); const [round, setRound] = useState(''); const [busy, setBusy] = useState(false)
  const [lines, setLines] = useState<Line[]>(fromPo ? fromPo.lines.map((l) => ({ stockItemId: l.stockItemId, quantity: String(Math.max(0, +l.orderedQty - +l.receivedQty)), unitPrice: String(+l.unitPrice), poLineId: l.id })).filter((l) => +l.quantity > 0) : [{ stockItemId: stock[0]?.id ?? '', quantity: '', unitPrice: '' }])
  const sub = est(lines); const total = sub + (Number(tax) || 0) + (Number(other) || 0) + (Number(round) || 0)
  async function submit(post: boolean) {
    setBusy(true)
    try {
      const g = await api<Grn>('/purchasing/receipts', send('POST', { outletId: outlet, vendorId, poId: fromPo?.id ?? null, invoiceNumber: invoice || null, invoiceDate: invDate || null, dueDate: due || null, taxTotal: tax || '0', otherCharges: other || '0', roundOff: round || '0', lines: clean(lines) }))
      if (post) { try { await api(`/purchasing/receipts/${g.id}/post`, send('POST')); ok(`Received. Stock updated (${g.number}).`) } catch (e) { fail(e); onDone(); return } } else ok(`Saved as a draft (${g.number}).`)
      onDone()
    } catch (e) { fail(e) } finally { setBusy(false) }
  }
  return (<div className="stack" aria-label="Receipt form"><div className="row between"><h3>Goods received{fromPo ? ` for ${fromPo.number}` : ''}</h3><button className="btn" onClick={onDone}>Back</button></div>
    <div className="row wrap"><select aria-label="Vendor" value={vendorId} disabled={!!fromPo} onChange={(e) => setVendorId(e.target.value)}>{vendors.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</select>
      <input aria-label="Vendor invoice number" placeholder="Vendor invoice no." value={invoice} onChange={(e) => setInvoice(e.target.value)} />
      <label>Invoice date <input type="date" value={invDate} onChange={(e) => setInvDate(e.target.value)} /></label><label>Due on <input type="date" value={due} onChange={(e) => setDue(e.target.value)} /></label></div>
    <LinesEditor stock={stock} lines={lines} setLines={setLines} />
    <div className="row wrap"><input aria-label="Tax" placeholder="Tax (as printed)" inputMode="decimal" value={tax} onChange={(e) => setTax(e.target.value)} /><input aria-label="Other charges" placeholder="Other charges" inputMode="decimal" value={other} onChange={(e) => setOther(e.target.value)} /><input aria-label="Round off" placeholder="Round off" inputMode="decimal" value={round} onChange={(e) => setRound(e.target.value)} /></div>
    <p>Items {rupees(sub.toFixed(2))} · Invoice total {rupees(total.toFixed(2))}</p>
    <div className="row"><button className="btn primary" disabled={busy || lines.length === 0 || !invoice.trim()} onClick={() => submit(true)}>Receive and add to stock</button><button className="btn" disabled={busy || lines.length === 0} onClick={() => submit(false)}>Save draft</button></div>
    {!invoice.trim() && <p className="muted">The vendor's invoice number is needed to add the goods to stock.</p>}</div>)
}

function Receipts(p: P) {
  const { outlet, fail, ok } = p
  const [list, setList] = useState<GrnRow[]>([]); const [open, setOpen] = useState<Grn | null>(null); const [adding, setAdding] = useState(false); const [reason, setReason] = useState(''); const [voiding, setVoiding] = useState(false)
  const load = useCallback(() => api<GrnRow[]>(`/purchasing/receipts?outletId=${outlet}`).then((l) => setList(Array.isArray(l) ? l : [])).catch(fail), [outlet]) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => { void load() }, [load])
  const act = async (fn: () => Promise<unknown>, done: string) => { try { await fn(); ok(done); setOpen(null); setVoiding(false); setReason(''); void load() } catch (e) { fail(e) } }
  if (adding) return <ReceiptForm {...p} onDone={() => { setAdding(false); void load() }} />
  if (open) return (<div className="stack" aria-label="Receipt"><div className="row between"><h3>{open.number} · {open.vendorName}</h3><button className="btn" onClick={() => setOpen(null)}>Back</button></div>
    <p>{STATUS[open.status] ?? open.status} · Invoice {open.invoiceNumber ?? '—'} {open.invoiceDate ?? ''}{open.poNumber ? ` · order ${open.poNumber}` : ''}{open.voidReason ? ` · ${open.voidReason}` : ''}</p>
    <table className="table"><thead><tr><th>Item</th><th>Qty</th><th>Price</th><th>Amount</th></tr></thead><tbody>{open.lines.map((l, i) => <tr key={i}><td>{l.itemName}{l.priceAlert && <strong title="Price changed a lot since the last purchase"> ⚠ {l.priceChangePercent}%</strong>}</td><td>{+l.quantity} {l.purchaseUnit}</td><td>{rupees(l.unitPrice)}</td><td>{rupees(l.lineAmount)}</td></tr>)}</tbody></table>
    <p>Tax {rupees(open.taxTotal)} · Other {rupees(open.otherCharges)} · Round off {rupees(open.roundOff)} · <strong>Total {rupees(open.total)}</strong> · Paid {rupees(open.paid)}</p>
    {voiding ? <div className="row wrap"><input aria-label="Reason" placeholder="Why is it voided?" value={reason} onChange={(e) => setReason(e.target.value)} /><button className="btn" disabled={!reason.trim()} onClick={() => act(() => api(`/purchasing/receipts/${open.id}/void`, send('POST', { reason })), 'Receipt voided. Stock taken back off.')}>Confirm void</button></div> : (
      <div className="row wrap">{open.status === 'DRAFT' && <><button className="btn primary" onClick={() => act(() => api(`/purchasing/receipts/${open.id}/post`, send('POST')), 'Posted. Stock updated.')}>Post to stock</button><button className="btn" onClick={() => act(() => api(`/purchasing/receipts/${open.id}`, { method: 'DELETE' }), 'Draft deleted.')}>Delete draft</button></>}
        {open.status === 'POSTED' && <button className="btn" onClick={() => setVoiding(true)}>Void receipt</button>}</div>)}</div>)
  return (<div className="stack" aria-label="Goods received"><div><button className="btn primary" disabled={p.vendors.length === 0 || p.stock.length === 0} onClick={() => setAdding(true)}>Goods received</button></div>
    {list.length === 0 ? <p className="muted">Nothing received yet.</p> : <table className="table"><thead><tr><th>No.</th><th>Vendor</th><th>Invoice</th><th>Status</th><th>Total</th><th></th></tr></thead><tbody>{list.map((g) => <tr key={g.id}><td>{g.number}</td><td>{g.vendorName}</td><td>{g.invoiceNumber ?? '—'}</td><td>{STATUS[g.status] ?? g.status}</td><td>{rupees(g.total)}</td><td><button className="btn" onClick={async () => { try { setOpen(await api<Grn>(`/purchasing/receipts/${g.id}`)) } catch (e) { fail(e) } }}>Open</button></td></tr>)}</tbody></table>}</div>)
}

function Pay({ outlet, vendors, fail, ok }: Omit<P, 'stock'>) {
  const [pay, setPay] = useState<Payables | null>(null); const [pays, setPays] = useState<Payment[]>([]); const [vendorId, setVendorId] = useState(''); const [amount, setAmount] = useState(''); const [method, setMethod] = useState('UPI'); const [ref, setRef] = useState('')
  const load = useCallback(() => { api<Payables>(`/purchasing/payables?outletId=${outlet}`).then((x) => setPay(x && Array.isArray(x.vendors) ? x : null)).catch(fail); api<Payment[]>('/purchasing/payments').then((l) => setPays(Array.isArray(l) ? l : [])).catch(fail) }, [outlet]) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => { void load() }, [load])
  const open = (pay?.invoices ?? []).filter((i) => i.vendorId === vendorId)
  const allocations = () => { let left = Number(amount) || 0; const out: { grnId: string; amount: string }[] = []; for (const i of open) { if (left <= 0) break; const a = Math.min(left, Number(i.balance)); out.push({ grnId: i.grnId, amount: a.toFixed(2) }); left -= a } return out }
  async function record() {
    try { await api('/purchasing/payments', send('POST', { vendorId, outletId: outlet, amount, method, reference: ref || null, allocations: allocations() })); ok('Payment recorded against the oldest invoices first.'); setAmount(''); setRef(''); load() } catch (e) { fail(e) }
  }
  return (<div className="stack" aria-label="Pay vendors">
    <p><strong>You owe {rupees(pay?.totalDue ?? '0')}</strong>{pay ? ` as of ${pay.asOf}` : ''}</p>
    {pay && pay.vendors.length > 0 ? <table className="table"><thead><tr><th>Vendor</th><th>Owed</th><th>Not yet due</th><th>1–30 days late</th><th>31–60</th><th>60+</th><th>Credits</th></tr></thead><tbody>{pay.vendors.map((v) => <tr key={v.vendorId}><td>{v.vendorName}</td><td>{rupees(v.balance)}</td><td>{rupees(v.current)}</td><td>{rupees(v.days1to30)}</td><td>{rupees(v.days31to60)}</td><td>{rupees(v.days61plus)}</td><td>{rupees(v.credits)}</td></tr>)}</tbody></table> : <p className="muted">No unpaid invoices.</p>}
    <h3>Record a payment</h3>
    <div className="row wrap"><select aria-label="Vendor" value={vendorId} onChange={(e) => setVendorId(e.target.value)}><option value="">Choose vendor</option>{vendors.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</select>
      <input aria-label="Amount" inputMode="decimal" placeholder="Amount ₹" value={amount} onChange={(e) => setAmount(e.target.value)} />
      <select aria-label="Method" value={method} onChange={(e) => setMethod(e.target.value)}>{['UPI', 'CASH', 'BANK_TRANSFER', 'CHEQUE', 'CARD', 'OTHER'].map((m) => <option key={m} value={m}>{m.replace('_', ' ').toLowerCase()}</option>)}</select>
      <input aria-label="Reference" placeholder="Reference (optional)" value={ref} onChange={(e) => setRef(e.target.value)} /><button className="btn primary" disabled={!vendorId || !(Number(amount) > 0)} onClick={record}>Record payment</button></div>
    {vendorId && <p className="muted">{open.length === 0 ? 'This vendor has no unpaid invoices.' : `Unpaid: ${open.map((i) => `${i.invoiceNumber ?? i.grnNumber} ${rupees(i.balance)}`).join(', ')}`}</p>}
    <h3>Recent payments</h3>
    {pays.length === 0 ? <p className="muted">None yet.</p> : <table className="table"><thead><tr><th>Date</th><th>Vendor</th><th>Amount</th><th>Method</th><th></th></tr></thead><tbody>{pays.map((x) => <tr key={x.id}><td>{x.paidOn}</td><td>{x.vendorName}</td><td>{x.voidedAt ? <s>{rupees(x.amount)}</s> : rupees(x.amount)}</td><td>{x.method.replace('_', ' ').toLowerCase()}</td><td>{x.voidedAt ? 'Voided' : <button className="btn" onClick={async () => { try { await api(`/purchasing/payments/${x.id}/void`, send('POST')); ok('Payment voided.'); load() } catch (e) { fail(e) } }}>Void</button>}</td></tr>)}</tbody></table>}</div>)
}

function Returns({ outlet, stock, vendors, fail, ok }: P) {
  const [list, setList] = useState<Ret[]>([]); const [adding, setAdding] = useState(false); const [vendorId, setVendorId] = useState(vendors[0]?.id ?? ''); const [reason, setReason] = useState(''); const [lines, setLines] = useState<Line[]>([{ stockItemId: stock[0]?.id ?? '', quantity: '', unitPrice: '' }])
  const load = useCallback(() => api<Ret[]>(`/purchasing/returns?outletId=${outlet}`).then((l) => setList(Array.isArray(l) ? l : [])).catch(fail), [outlet]) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => { void load() }, [load])
  async function submit() { try { await api('/purchasing/returns', send('POST', { outletId: outlet, vendorId, reason, lines: lines.map((l) => ({ stockItemId: l.stockItemId, quantity: l.quantity })) })); ok('Return recorded. Stock taken off and the vendor credited.'); setAdding(false); setReason(''); void load() } catch (e) { fail(e) } }
  if (adding) return (<div className="stack" aria-label="Return form"><h3>Return to vendor</h3>
    <div className="row wrap"><select aria-label="Vendor" value={vendorId} onChange={(e) => setVendorId(e.target.value)}>{vendors.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</select><input aria-label="Reason" placeholder="Why are you returning it?" value={reason} onChange={(e) => setReason(e.target.value)} /></div>
    <LinesEditor stock={stock} lines={lines} setLines={setLines} price={false} />
    <div className="row"><button className="btn primary" disabled={!vendorId || !reason.trim() || lines.length === 0} onClick={submit}>Record return</button><button className="btn" onClick={() => setAdding(false)}>Back</button></div></div>)
  return (<div className="stack" aria-label="Returns"><div><button className="btn primary" disabled={vendors.length === 0 || stock.length === 0} onClick={() => setAdding(true)}>Return to vendor</button></div>
    {list.length === 0 ? <p className="muted">No returns.</p> : <table className="table"><thead><tr><th>No.</th><th>Vendor</th><th>Reason</th><th>Credit</th></tr></thead><tbody>{list.map((r) => <tr key={r.id}><td>{r.number}</td><td>{r.vendorName}</td><td>{r.reason}</td><td>{rupees(r.creditAmount)}</td></tr>)}</tbody></table>}</div>)
}
