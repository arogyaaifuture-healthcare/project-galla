import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import { Table } from '../../components/ui/Table'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
type Scope = { outlet: string; from: string; to: string }
const qs = (s: Scope) => `outletId=${s.outlet}&from=${s.from}&to=${s.to}`

/** Loads one books report for the chosen outlet and dates and shows its error or a loading line. */
function useReport<T>(path: string, s: Scope, deps: unknown[] = []) {
  const [data, setData] = useState<T | null>(null); const [error, setError] = useState<string | null>(null)
  useEffect(() => {
    let live = true; setData(null); setError(null)
    api<T>(path).then((d) => { if (live) setData(d) }).catch((e) => { if (live) setError(msg(e)) })
    return () => { live = false }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [path, s.outlet, s.from, s.to, ...deps])
  return { data, error }
}
const Wait = ({ error }: { error: string | null }) => error ? <div role="alert" className="alert">{error}</div> : <p role="status" className="muted">Loading…</p>

/* ---------- Health check ---------- */
type Finding = { severity: 'ALERT' | 'WARN' | 'INFO'; title: string; detail: string }
const SEV: Record<string, [string, string]> = { ALERT: ['bad', 'Needs action'], WARN: ['warn', 'Look at this'], INFO: ['info', 'For your information'] }
export function ChecksTab({ scope }: { scope: Scope }) {
  const { data, error } = useReport<{ findings: Finding[] }>(`/books/checks?${qs(scope)}`, scope)
  if (!data) return <Wait error={error} />
  return (
    <section className="stack" aria-label="Health check">
      <p className="muted">Galla reads your bills, payments, purchases and expenses for these dates and tells you in plain words what looks wrong or needs a decision.</p>
      <ul className="plain stack">{data.findings.map((f, i) => (
        <li key={i} className={`panel stack finding ${SEV[f.severity][0]}`}>
          <div className="row between"><strong>{f.title}</strong><span className={`tag ${SEV[f.severity][0]}`}>{SEV[f.severity][1]}</span></div>
          <div>{f.detail}</div>
        </li>))}</ul>
    </section>)
}

/* ---------- Day book ---------- */
type DayRow = { date: string; kind: string; ref: string; party: string; note: string; amount: string }
type DayBook = { rows: DayRow[]; totals: { sales: string; refunds: string; purchases: string; vendorPaid: string; expenses: string } }
const KIND: Record<string, [string, string]> = { SALE: ['ok', 'Sale'], REFUND: ['bad', 'Refund'], PURCHASE: ['warn', 'Purchase'], VENDOR_PAYMENT: ['info', 'Paid to vendor'], EXPENSE: ['bad', 'Expense'] }
export function DayBookTab({ scope }: { scope: Scope }) {
  const { data, error } = useReport<DayBook>(`/books/day-book?${qs(scope)}`, scope)
  const [kind, setKind] = useState('ALL')
  if (!data) return <Wait error={error} />
  const rows = data.rows.filter((r) => kind === 'ALL' || r.kind === kind)
  const t = data.totals
  return (
    <section className="stack" aria-label="Day book">
      <dl className="stat-row">
        <div className="stat"><dt>Sales</dt><dd>{rupees(t.sales)}</dd></div><div className="stat"><dt>Refunds</dt><dd>{rupees(t.refunds)}</dd></div>
        <div className="stat"><dt>Purchases</dt><dd>{rupees(t.purchases)}</dd></div><div className="stat"><dt>Paid to vendors</dt><dd>{rupees(t.vendorPaid)}</dd></div><div className="stat"><dt>Expenses</dt><dd>{rupees(t.expenses)}</dd></div>
      </dl>
      <div className="toolbar"><label>Show <select value={kind} onChange={(e) => setKind(e.target.value)}><option value="ALL">Everything</option>{Object.entries(KIND).map(([k, [, l]]) => <option key={k} value={k}>{l}</option>)}</select></label></div>
      <Table<DayRow> rows={rows} rowKey={(r) => r.kind + r.ref + r.date + r.party + r.amount + r.note} pageSize={20} emptyMessage="Nothing was recorded in these dates."
        columns={[
          { key: 'd', header: 'Date', render: (r) => r.date, sortValue: (r) => r.date },
          { key: 'k', header: 'Type', render: (r) => <span className={`tag ${KIND[r.kind]?.[0] ?? ''}`}>{KIND[r.kind]?.[1] ?? r.kind}</span> },
          { key: 'r', header: 'Reference', render: (r) => r.ref },
          { key: 'p', header: 'Party', render: (r) => r.party },
          { key: 'n', header: 'Details', render: (r) => <span className="muted">{r.note}</span> },
          { key: 'a', header: 'Amount', numeric: true, render: (r) => <strong>{rupees(r.amount)}</strong>, sortValue: (r) => Number(r.amount) },
        ]} />
      <p className="muted">Purchases are stock bills received; they become cash going out only when you pay the vendor.</p>
    </section>)
}

/* ---------- Profit and loss ---------- */
type Pnl = { sales: string; creditNotes: string; income: string; purchases: string; purchaseReturns: string; costOfPurchases: string; expenses: { name: string; amount: string }[]; expensesTotal: string; netProfit: string; marginPercent: string; previous: { income: string; purchases: string; expenses: string; profit: string }; previousFrom: string; previousTo: string }
const change = (now: string, was: string) => { const a = Number(now), b = Number(was); if (!b) return null; const p = Math.round(((a - b) / Math.abs(b)) * 100); return p === 0 ? 'same as before' : `${p > 0 ? '▲' : '▼'} ${Math.abs(p)}% vs before` }
export function ProfitLossTab({ scope }: { scope: Scope }) {
  const { data: p, error } = useReport<Pnl>(`/books/profit-loss?${qs(scope)}`, scope)
  if (!p) return <Wait error={error} />
  const profit = Number(p.netProfit)
  const row = (label: string, value: string, strong = false, note?: string | null) => <tr><td>{strong ? <strong>{label}</strong> : label}{note && <span className="muted"> · {note}</span>}</td><td className="num">{strong ? <strong>{rupees(value)}</strong> : rupees(value)}</td></tr>
  return (
    <section className="stack" aria-label="Profit and loss">
      <dl className="stat-row">
        <div className="stat"><dt>Income</dt><dd>{rupees(p.income)}</dd><span className="muted">{change(p.income, p.previous.income)}</span></div>
        <div className="stat"><dt>Stock bought</dt><dd>{rupees(p.costOfPurchases)}</dd><span className="muted">{change(p.costOfPurchases, p.previous.purchases)}</span></div>
        <div className="stat"><dt>Running costs</dt><dd>{rupees(p.expensesTotal)}</dd><span className="muted">{change(p.expensesTotal, p.previous.expenses)}</span></div>
        <div className="stat"><dt>{profit >= 0 ? 'Profit' : 'Loss'}</dt><dd><span className={`tag ${profit >= 0 ? 'ok' : 'bad'}`} style={{ fontSize: '1.2rem' }}>{rupees(p.netProfit)}</span></dd><span className="muted">{p.marginPercent}% of income</span></div>
      </dl>
      <div className="table-wrap"><table className="table" aria-label="Profit and loss statement">
        <thead><tr><th>Item</th><th className="num">Amount</th></tr></thead>
        <tbody>
          {row('Sales (without GST)', p.sales)}{Number(p.creditNotes) > 0 && row('Less: refunds (credit notes)', p.creditNotes)}{row('Income', p.income, true)}
          {row('Stock bought', p.purchases)}{Number(p.purchaseReturns) > 0 && row('Less: returned to vendors', p.purchaseReturns)}{row('Cost of stock', p.costOfPurchases, true)}
          {p.expenses.map((x) => row(x.name, x.amount))}{row('Running costs', p.expensesTotal, true)}
        </tbody>
        <tfoot><tr><td>{profit >= 0 ? 'Net profit' : 'Net loss'}</td><td className="num">{rupees(p.netProfit)}</td></tr></tfoot>
      </table></div>
      <p className="muted">All figures are without GST. “Stock bought” is what you purchased in these dates, not what you used, so it can swing from week to week. “Before” means the same number of days just before ({p.previousFrom} to {p.previousTo}).</p>
    </section>)
}

/* ---------- Cash and bank ---------- */
type CashRow = { method: string; collected: string; expenses: string; vendorPaid: string; net: string }
const METHOD: Record<string, string> = { CASH: 'Cash', UPI: 'UPI', CARD: 'Card', BANK: 'Bank / cheque' }
export function CashBookTab({ scope }: { scope: Scope }) {
  const { data, error } = useReport<{ rows: CashRow[]; net: string }>(`/books/cash-book?${qs(scope)}`, scope)
  if (!data) return <Wait error={error} />
  return (
    <section className="stack" aria-label="Cash and bank">
      <dl className="stat-row"><div className="stat"><dt>Net movement</dt><dd>{rupees(data.net)}</dd></div></dl>
      <Table<CashRow> rows={data.rows} rowKey={(r) => r.method} pageSize={10} emptyMessage="No money moved in these dates."
        columns={[
          { key: 'm', header: 'How', render: (r) => <strong>{METHOD[r.method] ?? r.method}</strong> },
          { key: 'c', header: 'Received from sales', numeric: true, render: (r) => rupees(r.collected) },
          { key: 'e', header: 'Spent on expenses', numeric: true, render: (r) => rupees(r.expenses) },
          { key: 'v', header: 'Paid to vendors', numeric: true, render: (r) => rupees(r.vendorPaid) },
          { key: 'n', header: 'Net', numeric: true, render: (r) => <strong>{rupees(r.net)}</strong>, sortValue: (r) => Number(r.net) },
        ]} />
      <p className="muted">Received amounts are after refunds and without tips. Counting the actual cash in the drawer is done in Close day.</p>
    </section>)
}

/* ---------- Money owed ---------- */
type Dues = { vendors: { vendorId: string; vendor: string; billed: string; paid: string; outstanding: string; overdue: string; oldestDue: string | null }[]; vendorTotal: string; vendorOverdue: string; customers: { name: string; phone: string; owes: string }[]; customerTotal: string }
export function DuesTab({ outlet }: { outlet: string }) {
  const { data, error } = useReport<Dues>(`/books/dues?outletId=${outlet}`, { outlet, from: '', to: '' })
  if (!data) return <Wait error={error} />
  return (
    <section className="stack" aria-label="Money owed">
      <dl className="stat-row">
        <div className="stat"><dt>You owe vendors</dt><dd>{rupees(data.vendorTotal)}</dd></div>
        <div className="stat"><dt>Overdue</dt><dd>{Number(data.vendorOverdue) > 0 ? <span className="tag bad" style={{ fontSize: '1.2rem' }}>{rupees(data.vendorOverdue)}</span> : rupees(data.vendorOverdue)}</dd></div>
        <div className="stat"><dt>Customers owe you</dt><dd>{rupees(data.customerTotal)}</dd></div>
      </dl>
      <h3>Vendors</h3>
      <Table<Dues['vendors'][number]> rows={data.vendors} rowKey={(r) => r.vendorId} pageSize={10} emptyMessage="You do not owe any vendor."
        columns={[
          { key: 'v', header: 'Vendor', render: (r) => <strong>{r.vendor}</strong>, sortValue: (r) => r.vendor.toLowerCase() },
          { key: 'b', header: 'Billed', numeric: true, render: (r) => rupees(r.billed) },
          { key: 'p', header: 'Paid', numeric: true, render: (r) => rupees(r.paid) },
          { key: 'o', header: 'Owed', numeric: true, render: (r) => <strong>{rupees(r.outstanding)}</strong>, sortValue: (r) => Number(r.outstanding) },
          { key: 'd', header: 'Overdue', numeric: true, render: (r) => Number(r.overdue) > 0 ? <span className="tag bad">{rupees(r.overdue)}</span> : <span className="muted">—</span>, sortValue: (r) => Number(r.overdue) },
          { key: 'n', header: 'Oldest due date', render: (r) => r.oldestDue ?? <span className="muted">—</span> },
        ]} />
      <h3>Customers</h3>
      <Table<Dues['customers'][number]> rows={data.customers} rowKey={(r) => r.phone + r.name} pageSize={10} emptyMessage="No customer owes you anything."
        columns={[{ key: 'n', header: 'Customer', render: (r) => <strong>{r.name}</strong>, sortValue: (r) => r.name.toLowerCase() }, { key: 'p', header: 'Phone', render: (r) => r.phone }, { key: 'o', header: 'Owes', numeric: true, render: (r) => <span className="tag bad">{rupees(r.owes)}</span>, sortValue: (r) => Number(r.owes) }]} />
      <p className="muted">Vendor bills are recorded under Stock. Customer credit is taken and collected under Guests.</p>
    </section>)
}

/* ---------- Expenses ---------- */
type Expense = { id: string; date: string; category: string; vendor: string | null; amount: string; gst: string; paidVia: string; note: string | null; billRef: string | null; voided: boolean; voidReason: string | null }
const CATEGORIES = ['Rent', 'Salaries', 'Electricity', 'Gas / fuel', 'Water', 'Repairs and maintenance', 'Marketing', 'Internet and phone', 'Packaging', 'Cleaning', 'Licences and fees', 'Bank charges', 'Delivery', 'Other']
export function ExpensesTab({ scope, canVoid }: { scope: Scope; canVoid: boolean }) {
  const [rows, setRows] = useState<Expense[] | null>(null); const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const today = new Date().toLocaleDateString('en-CA')
  const [f, setF] = useState({ date: today, category: 'Rent', vendor: '', amount: '', gst: '', paidVia: 'CASH', note: '', billRef: '' })
  const load = useCallback(() => api<Expense[]>(`/books/expenses?${qs(scope)}`).then(setRows).catch((e) => setError(msg(e))), [scope])
  useEffect(() => { setRows(null); void load() }, [load])
  async function add(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null); setOk(null)
    try {
      await api('/books/expenses', { method: 'POST', body: JSON.stringify({ outletId: scope.outlet, date: f.date, category: f.category, vendor: f.vendor, amount: f.amount, gst: f.gst || '0', paidVia: f.paidVia, note: f.note, billRef: f.billRef }) })
      setOk('Expense saved.'); setF({ ...f, vendor: '', amount: '', gst: '', note: '', billRef: '' }); await load()
    } catch (x) { setError(msg(x)) } finally { setBusy(false) }
  }
  async function cancel(x: Expense) {
    const reason = window.prompt(`Why is this ${x.category} expense wrong? It stays in the history as cancelled.`)
    if (!reason || reason.trim().length < 3) return
    setError(null)
    try { await api(`/books/expenses/${x.id}/void`, { method: 'POST', body: JSON.stringify({ reason: reason.trim() }) }); await load() } catch (e) { setError(msg(e)) }
  }
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value })
  return (
    <section className="stack" aria-label="Expenses">
      <form className="panel stack" onSubmit={add} aria-label="Add an expense">
        <h3>Add an expense</h3>
        <div className="form-grid" style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit,minmax(170px,1fr))', gap: 10 }}>
          <label>Date<input type="date" required max={today} value={f.date} onChange={set('date')} /></label>
          <label>Category<input required list="exp-cats" maxLength={40} value={f.category} onChange={set('category')} /></label>
          <label>Paid to (optional)<input maxLength={80} value={f.vendor} onChange={set('vendor')} /></label>
          <label>Amount (₹, with GST)<input required inputMode="decimal" pattern="\d{1,10}(\.\d{1,2})?" value={f.amount} onChange={set('amount')} /></label>
          <label>of which GST (₹)<input inputMode="decimal" pattern="\d{0,10}(\.\d{1,2})?" value={f.gst} onChange={set('gst')} placeholder="0" /></label>
          <label>Paid by<select value={f.paidVia} onChange={set('paidVia')}><option value="CASH">Cash</option><option value="UPI">UPI</option><option value="CARD">Card</option><option value="BANK">Bank / cheque</option></select></label>
          <label>Bill number (optional)<input maxLength={40} value={f.billRef} onChange={set('billRef')} /></label>
          <label>Note (optional)<input maxLength={200} value={f.note} onChange={set('note')} /></label>
        </div>
        <datalist id="exp-cats">{CATEGORIES.map((c) => <option key={c} value={c} />)}</datalist>
        <div><button className="btn primary" disabled={busy || !f.amount}>Save expense</button></div>
      </form>
      {error && <div role="alert" className="alert">{error}</div>}
      {ok && <div role="status" className="banner">{ok}</div>}
      {!rows ? <p role="status" className="muted">Loading…</p> : (
        <Table<Expense> rows={rows} rowKey={(r) => r.id} pageSize={10} emptyMessage="No expenses in these dates. Add rent, salaries, electricity and other costs above."
          columns={[
            { key: 'd', header: 'Date', render: (r) => r.date, sortValue: (r) => r.date },
            { key: 'c', header: 'Category', render: (r) => <>{r.voided ? <s>{r.category}</s> : <strong>{r.category}</strong>}{r.vendor ? <div className="muted">{r.vendor}</div> : null}</> },
            { key: 'a', header: 'Amount', numeric: true, render: (r) => r.voided ? <s>{rupees(r.amount)}</s> : rupees(r.amount), sortValue: (r) => Number(r.amount) },
            { key: 'g', header: 'GST', numeric: true, render: (r) => Number(r.gst) > 0 ? rupees(r.gst) : <span className="muted">—</span> },
            { key: 'p', header: 'Paid by', render: (r) => r.paidVia },
            { key: 'n', header: 'Notes', render: (r) => r.voided ? <span className="tag bad">Cancelled: {r.voidReason}</span> : <span className="muted">{[r.billRef, r.note].filter(Boolean).join(' · ')}</span> },
            { key: 'x', header: '', render: (r) => !r.voided && canVoid ? <button type="button" className="btn small danger" onClick={() => void cancel(r)}>Cancel entry</button> : null },
          ]} />)}
    </section>)
}

/* ---------- GST position (shown under GST) ---------- */
type GstPos = { outputTax: string; creditNoteTax: string; inputOnPurchases: string; inputOnExpenses: string; netPayable: string }
export function GstPositionCard({ scope }: { scope: Scope }) {
  const { data, error } = useReport<GstPos>(`/books/gst-position?${qs(scope)}`, scope)
  if (!data) return error ? <Wait error={error} /> : null
  const pay = Number(data.netPayable)
  return (
    <section className="panel stack" aria-label="GST position">
      <h3>GST position (estimate)</h3>
      <dl className="stat-row">
        <div className="stat"><dt>Tax collected on sales</dt><dd>{rupees(String(Number(data.outputTax) - Number(data.creditNoteTax)))}</dd></div>
        <div className="stat"><dt>Tax paid on purchases</dt><dd>{rupees(data.inputOnPurchases)}</dd></div>
        <div className="stat"><dt>Tax paid on expenses</dt><dd>{rupees(data.inputOnExpenses)}</dd></div>
        <div className="stat"><dt>{pay >= 0 ? 'To pay' : 'Credit'}</dt><dd><span className={`tag ${pay > 0 ? 'warn' : 'ok'}`} style={{ fontSize: '1.2rem' }}>{rupees(String(Math.abs(pay)))}</span></dd></div>
      </dl>
      <p className="muted">Tax collected is after refunds. Input tax is only what you typed into purchase bills and expenses; what you may claim is for your accountant to decide.</p>
    </section>)
}
