import { useEffect, useState } from 'react'
import { api, apiBlob, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import { Table } from '../../components/ui/Table'
import { CashBookTab, ChecksTab, DayBookTab, DuesTab, ExpensesTab, GstPositionCard, ProfitLossTab } from './BooksTabs'

type Rate = { ratePercent: string; taxable: string; cgst: string; sgst: string; igst: string; otherTax: string; tax: string }
type B2b = { date: string; billNumber: string; buyerGstin: string; buyerName: string; placeOfSupply: string; taxable: string; tax: string; total: string }
type Hsn = { hsn: string; ratePercent: string; quantity: string; taxable: string; tax: string }
type Gst = { from: string; to: string; gstin: string; b2cByRate: Rate[]; b2b: B2b[]; hsn: Hsn[]; creditNotes: { count: number; taxable: string; tax: string; total: string }; totalTaxable: string; totalTax: string }
type Method = { method: string; payments: number; collected: string; tips: string; refunded: string; net: string }
type Pay = { from: string; to: string; methods: Method[]; totalCollected: string; totalTips: string; totalRefunded: string }
type Reg = { date: string; billNumber: string; status: string; customer: string; buyerGstin: string; taxable: string; discount: string; serviceCharge: string; cgst: string; sgst: string; igst: string; otherTax: string; tax: string; roundOff: string; total: string; paidBy: string }
type Cn = { date: string; number: string; billNumber: string; reason: string; refundMethod: string; taxable: string; tax: string; total: string }
type Tab = 'overview' | 'checks' | 'daybook' | 'register' | 'pnl' | 'cash' | 'expenses' | 'dues' | 'gst' | 'credit' | 'payments' | 'files' | 'names'
const TABS: [Tab, string][] = [['overview', 'Overview'], ['checks', 'Health check'], ['daybook', 'Day book'], ['register', 'Sales register'], ['pnl', 'Profit & loss'], ['cash', 'Cash & bank'], ['expenses', 'Expenses'], ['dues', 'Money owed'], ['gst', 'GST'], ['credit', 'Credit notes'], ['payments', 'Payments'], ['files', 'Downloads'], ['names', 'Tally names']]
const sum = (l: string[]) => (l.reduce((s, v) => s + Math.round(Number(v) * 100), 0) / 100).toFixed(2)
type Settings = { companyName: string; ledgers: Record<string, string>; defaults: Record<string, string> }

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
const METHOD: Record<string, string> = { CASH: 'Cash', CARD: 'Card', UPI: 'UPI', OTHER: 'Other', ON_ACCOUNT: 'Customer credit', LOYALTY: 'Loyalty' }
const LEDGER: Record<string, string> = { cash: 'Cash', card: 'Card', upi: 'UPI', other: 'Other payments', onAccount: 'Customer credit', loyalty: 'Loyalty points', unpaid: 'Unpaid bills', salesTemplate: 'Sales (use {rate} for the tax rate)', cgst: 'CGST', sgst: 'SGST', igst: 'IGST', otherTax: 'Other tax', roundOff: 'Round off', salesReturn: 'Sales returns', returnTax: 'Tax on returns' }
const REPORTS: [string, string, string][] = [['register', 'Sales register', 'Every bill with its tax split'], ['gst', 'GST summary', 'By tax rate, B2B invoices and HSN'], ['credit-notes', 'Credit notes', 'Refunds against bills'], ['payments', 'Payments', 'Collected, tips and refunds by method']]

function save(blob: Blob, name: string) { const url = URL.createObjectURL(blob); const a = document.createElement('a'); a.href = url; a.download = name; a.click(); URL.revokeObjectURL(url) }

/** Accounting: reports and files for the accountant (CSV, Tally). Owners and accountants download and change ledger names; managers can look. */
export default function AccountingPage({ canExport }: { canExport: boolean }) {
  const today = new Date()
  const [outlet, setOutlet] = useState<string | null>(null)
  const [from, setFrom] = useState(iso(new Date(today.getFullYear(), today.getMonth(), 1)))
  const [to, setTo] = useState(iso(today))
  const [gst, setGst] = useState<Gst | null>(null)
  const [pay, setPay] = useState<Pay | null>(null)
  const [set, setSet] = useState<Settings | null>(null)
  const [company, setCompany] = useState(''); const [ledgers, setLedgers] = useState<Record<string, string>>({})
  const [err, setErr] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)

  const loadSettings = (s: Settings) => { setSet(s); setCompany(s.companyName ?? ''); setLedgers({ ...s.defaults, ...s.ledgers }) }
  useEffect(() => {
    let live = true
    Promise.all([api<{ id: string }[]>('/outlets'), api<Settings>('/accounting/settings')]).then(([l, s]) => { if (!live) return; setOutlet(l[0]?.id ?? null); loadSettings(s) }).catch((e) => { if (live) setErr(msg(e)) })
    return () => { live = false }
  }, [])

  const range = from && to && from <= to
  const q = `outletId=${outlet}&from=${from}&to=${to}`
  useEffect(() => {
    if (!outlet || !range) return
    let live = true; setErr(null)
    Promise.all([api<Gst>(`/accounting/gst-summary?${q}`), api<Pay>(`/accounting/payments?${q}`)]).then(([g, p]) => { if (live) { setGst(g); setPay(p) } }).catch((e) => { if (live) { setGst(null); setPay(null); setErr(msg(e)) } })
    return () => { live = false }
  }, [outlet, from, to, range, q])

  const preset = (kind: 'today' | 'yesterday' | 'month' | 'last') => {
    const n = new Date(); let a = n; let b = n
    if (kind === 'yesterday') { a = b = new Date(n.getFullYear(), n.getMonth(), n.getDate() - 1) }
    if (kind === 'month') a = new Date(n.getFullYear(), n.getMonth(), 1)
    if (kind === 'last') { a = new Date(n.getFullYear(), n.getMonth() - 1, 1); b = new Date(n.getFullYear(), n.getMonth(), 0) }
    setFrom(iso(a)); setTo(iso(b))
  }
  const download = async (path: string, name: string) => {
    setBusy(true); setErr(null); setOk(null)
    try { save(await apiBlob(`${path.startsWith('/') ? path : '/accounting/export/' + path}?${q}`), name); setOk(`Downloaded ${name}.`) } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }
  const saveSettings = async () => {
    setBusy(true); setErr(null); setOk(null)
    try { loadSettings(await api<Settings>('/accounting/settings', { method: 'PUT', body: JSON.stringify({ companyName: company.trim(), ledgers }) })); setOk('Tally names saved.') } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }

  const [tab, setTab] = useState<Tab>('overview'); const [reg, setReg] = useState<Reg[] | null>(null); const [cns, setCns] = useState<Cn[] | null>(null)
  useEffect(() => {
    if (!outlet || !range) return
    let live = true; setReg(null); setCns(null)
    if (tab === 'register') api<Reg[]>(`/accounting/sales-register?${q}`).then((r) => { if (live) setReg(Array.isArray(r) ? r : []) }).catch((e) => { if (live) setErr(msg(e)) })
    if (tab === 'credit') api<Cn[]>(`/accounting/credit-notes?${q}`).then((r) => { if (live) setCns(Array.isArray(r) ? r : []) }).catch((e) => { if (live) setErr(msg(e)) })
    return () => { live = false }
  }, [tab, outlet, range, q])

  if (err && !set) return <section className="panel stack"><h2>Accounting</h2><div role="alert" className="alert">{err}</div></section>
  if (!set || !outlet) return <p role="status" className="muted">Loading…</p>
  const rateTable = gst && (
    <Table<Rate> rows={gst.b2cByRate} rowKey={(r) => r.ratePercent} pageSize={10} emptyMessage="No sales in these dates."
      columns={[{ key: 'r', header: 'Rate', render: (r) => `${r.ratePercent}%` }, { key: 't', header: 'Taxable', numeric: true, render: (r) => rupees(r.taxable) }, { key: 'c', header: 'CGST', numeric: true, render: (r) => rupees(r.cgst) }, { key: 's', header: 'SGST', numeric: true, render: (r) => rupees(r.sgst) }, { key: 'i', header: 'IGST', numeric: true, render: (r) => rupees(r.igst) }, { key: 'x', header: 'Tax', numeric: true, render: (r) => <strong>{rupees(r.tax)}</strong> }]} />)
  const payTable = pay && (
    <Table<Method> rows={pay.methods} rowKey={(m) => m.method} pageSize={10} emptyMessage="No payments in these dates."
      columns={[{ key: 'm', header: 'Method', render: (m) => METHOD[m.method] ?? m.method }, { key: 'n', header: 'Payments', numeric: true, render: (m) => m.payments }, { key: 'c', header: 'Collected', numeric: true, render: (m) => rupees(m.collected) }, { key: 't', header: 'Tips', numeric: true, render: (m) => rupees(m.tips) }, { key: 'r', header: 'Refunded', numeric: true, render: (m) => rupees(m.refunded) }, { key: 'x', header: 'Net', numeric: true, render: (m) => <strong>{rupees(m.net)}</strong> }]} />)
  return (
    <div className="stack">
      <section className="panel stack">
        <h2>Accounting</h2>
        <p className="muted">Reports and files for your accountant. These are working papers built from your bills, not a GST return. Please have your accountant check them before filing.</p>
        <div className="toolbar">
          <label>From <input type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} /></label>
          <label>To <input type="date" value={to} min={from} onChange={(e) => setTo(e.target.value)} /></label>
          <span className="inline">
            <button type="button" className="btn small" onClick={() => preset('today')}>Today</button>
            <button type="button" className="btn small" onClick={() => preset('yesterday')}>Yesterday</button>
            <button type="button" className="btn small" onClick={() => preset('month')}>This month</button>
            <button type="button" className="btn small" onClick={() => preset('last')}>Last month</button>
          </span>
        </div>
        {!range && <div role="alert" className="alert">The start date must not be after the end date.</div>}
        {err && <div role="alert" className="alert">{err}</div>}
        {ok && <div role="status" className="banner">{ok}</div>}
        <div className="seg" role="tablist" aria-label="Accounting sections">
          {TABS.map(([id, label]) => <button key={id} type="button" role="tab" aria-selected={tab === id} className={tab === id ? 'on' : ''} onClick={() => setTab(id)}>{label}</button>)}
        </div>
      </section>

      {tab === 'overview' && gst && pay && (
        <section className="stack" aria-label="Summary">
          <dl className="stat-row">
            <div className="stat"><dt>Taxable sales</dt><dd>{rupees(gst.totalTaxable)}</dd></div>
            <div className="stat"><dt>Tax</dt><dd>{rupees(gst.totalTax)}</dd></div>
            <div className="stat"><dt>Collected</dt><dd>{rupees(pay.totalCollected)}</dd></div>
            <div className="stat"><dt>Refunded</dt><dd>{rupees(pay.totalRefunded)}</dd></div>
          </dl>
          {gst.gstin && <p className="muted">GSTIN on bills: {gst.gstin}</p>}
          <h3>GST by tax rate <span className="muted">(bills without a GSTIN)</span></h3>
          {rateTable}
          {gst.b2b.length > 0 && <p className="muted">{gst.b2b.length} business invoice{gst.b2b.length === 1 ? '' : 's'} with a customer GSTIN are listed under GST.</p>}
          {gst.creditNotes.count > 0 && <p className="muted">{gst.creditNotes.count} credit note{gst.creditNotes.count === 1 ? '' : 's'} worth {rupees(gst.creditNotes.total)} in these dates.</p>}
          <h3>Payments</h3>
          {payTable}
        </section>)}

      {range && tab === 'checks' && <ChecksTab scope={{ outlet, from, to }} />}
      {range && tab === 'daybook' && <DayBookTab scope={{ outlet, from, to }} />}
      {range && tab === 'pnl' && <ProfitLossTab scope={{ outlet, from, to }} />}
      {range && tab === 'cash' && <CashBookTab scope={{ outlet, from, to }} />}
      {range && tab === 'expenses' && <ExpensesTab scope={{ outlet, from, to }} canVoid={canExport} />}
      {tab === 'dues' && <DuesTab outlet={outlet} />}

      {tab === 'register' && (
        <section className="stack" aria-label="Sales register">
          {!reg ? <p role="status" className="muted">Loading…</p> : <>
            <dl className="stat-row"><div className="stat"><dt>Bills</dt><dd>{reg.length}</dd></div><div className="stat"><dt>Taxable</dt><dd>{rupees(sum(reg.map((r) => r.taxable)))}</dd></div><div className="stat"><dt>Tax</dt><dd>{rupees(sum(reg.map((r) => r.tax)))}</dd></div><div className="stat"><dt>Total</dt><dd>{rupees(sum(reg.map((r) => r.total)))}</dd></div></dl>
            <Table<Reg> rows={reg} rowKey={(r) => r.billNumber} pageSize={15} emptyMessage="No bills in these dates."
              columns={[
                { key: 'd', header: 'Date', render: (r) => r.date, sortValue: (r) => r.date },
                { key: 'b', header: 'Bill', render: (r) => <strong>{r.billNumber}</strong>, sortValue: (r) => r.billNumber },
                { key: 'c', header: 'Customer', render: (r) => <>{r.customer || <span className="muted">Walk-in</span>}{r.buyerGstin ? <div className="muted">{r.buyerGstin}</div> : null}</> },
                { key: 'tx', header: 'Taxable', numeric: true, render: (r) => rupees(r.taxable), sortValue: (r) => Number(r.taxable) },
                { key: 'ta', header: 'Tax', numeric: true, render: (r) => rupees(r.tax), sortValue: (r) => Number(r.tax) },
                { key: 'to', header: 'Total', numeric: true, render: (r) => <strong>{rupees(r.total)}</strong>, sortValue: (r) => Number(r.total) },
                { key: 'p', header: 'Paid by', render: (r) => r.paidBy },
                { key: 's', header: 'Status', render: (r) => <span className={`tag ${r.status === 'PAID' ? 'ok' : r.status === 'VOID' ? 'bad' : 'warn'}`}>{r.status}</span> },
              ]} /></>}
        </section>)}

      {tab === 'gst' && gst && (
        <section className="stack" aria-label="GST">
          {range && <GstPositionCard scope={{ outlet, from, to }} />}
          <h3>By tax rate <span className="muted">(bills without a GSTIN)</span></h3>{rateTable}
          <h3>Business invoices (B2B)</h3>
          <Table<B2b> rows={gst.b2b} rowKey={(r) => r.billNumber} pageSize={10} emptyMessage="No invoices with a customer GSTIN in these dates."
            columns={[{ key: 'd', header: 'Date', render: (r) => r.date }, { key: 'b', header: 'Invoice', render: (r) => <strong>{r.billNumber}</strong> }, { key: 'n', header: 'Buyer', render: (r) => <>{r.buyerName}<div className="muted">{r.buyerGstin}</div></> }, { key: 'p', header: 'Place of supply', render: (r) => r.placeOfSupply }, { key: 't', header: 'Taxable', numeric: true, render: (r) => rupees(r.taxable) }, { key: 'x', header: 'Tax', numeric: true, render: (r) => rupees(r.tax) }, { key: 'to', header: 'Total', numeric: true, render: (r) => <strong>{rupees(r.total)}</strong> }]} />
          <h3>By HSN / SAC code</h3>
          <Table<Hsn> rows={gst.hsn} rowKey={(r) => r.hsn + r.ratePercent} pageSize={10} emptyMessage="No HSN data in these dates."
            columns={[{ key: 'h', header: 'HSN / SAC', render: (r) => r.hsn || <span className="muted">Not set</span> }, { key: 'r', header: 'Rate', numeric: true, render: (r) => `${r.ratePercent}%` }, { key: 'q', header: 'Quantity', numeric: true, render: (r) => r.quantity }, { key: 't', header: 'Taxable', numeric: true, render: (r) => rupees(r.taxable) }, { key: 'x', header: 'Tax', numeric: true, render: (r) => rupees(r.tax) }]} />
        </section>)}

      {tab === 'credit' && (
        <section className="stack" aria-label="Credit notes">
          {!cns ? <p role="status" className="muted">Loading…</p> :
            <Table<Cn> rows={cns} rowKey={(r) => r.number} pageSize={10} emptyMessage="No credit notes (refunds) in these dates."
              columns={[{ key: 'd', header: 'Date', render: (r) => r.date, sortValue: (r) => r.date }, { key: 'n', header: 'Credit note', render: (r) => <strong>{r.number}</strong> }, { key: 'b', header: 'Against bill', render: (r) => r.billNumber }, { key: 'r', header: 'Reason', render: (r) => r.reason }, { key: 'm', header: 'Refunded by', render: (r) => METHOD[r.refundMethod] ?? r.refundMethod }, { key: 't', header: 'Taxable', numeric: true, render: (r) => rupees(r.taxable) }, { key: 'x', header: 'Tax', numeric: true, render: (r) => rupees(r.tax) }, { key: 'to', header: 'Total', numeric: true, render: (r) => <strong>{rupees(r.total)}</strong> }]} />}
        </section>)}

      {tab === 'payments' && pay && (
        <section className="stack" aria-label="Payments">
          <dl className="stat-row"><div className="stat"><dt>Collected</dt><dd>{rupees(pay.totalCollected)}</dd></div><div className="stat"><dt>Tips</dt><dd>{rupees(pay.totalTips)}</dd></div><div className="stat"><dt>Refunded</dt><dd>{rupees(pay.totalRefunded)}</dd></div></dl>
          {payTable}
        </section>)}

      {tab === 'files' && (
        <section className="panel stack">
          <h3>Download for your accountant</h3>
          {!canExport && <p className="muted">Downloads are for the owner and the accountant. You can look at the reports on the other tabs.</p>}
          <div className="qchips">
            {REPORTS.map(([k, label, hint]) => (
              <div key={k} className="stat stack">
                <div><strong>{label}</strong><div className="muted">{hint}</div></div>
                <button type="button" className="btn small primary" disabled={!canExport || !range || busy} onClick={() => download(`${k}.csv`, `${k}-${from}-to-${to}.csv`)} aria-label={`Download ${label} (CSV)`}>⬇ Download CSV</button>
              </div>))}
            {([['expenses', 'Expenses', 'Every expense you entered, with cancelled ones marked'], ['day-book', 'Day book', 'Sales, refunds, purchases, vendor payments and expenses in date order']] as const).map(([k, label, hint]) => (
              <div key={k} className="stat stack">
                <div><strong>{label}</strong><div className="muted">{hint}</div></div>
                <button type="button" className="btn small primary" disabled={!canExport || !range || busy} onClick={() => download(`/books/${k}.csv`, `${k}-${from}-to-${to}.csv`)} aria-label={`Download ${label} (CSV)`}>⬇ Download CSV</button>
              </div>))}
            <div className="stat stack">
              <div><strong>CA filing pack (ZIP)</strong><div className="muted">GSTR-1 working sheets by table, GSTR-3B working, sales register, expenses and day book, with a read-me. Working papers, not a return.</div></div>
              <button type="button" className="btn small primary" disabled={!canExport || !range || busy} onClick={() => download('/books/ca-pack.zip', `galla-ca-pack-${from}-to-${to}.zip`)} aria-label="Download CA filing pack">⬇ Download ZIP</button>
            </div>
            <div className="stat stack">
              <div><strong>Tally expense vouchers</strong><div className="muted">Payment vouchers for the expenses you typed in. In Tally the ledgers must exist: each expense category, “Input GST” and “Bank account”.</div></div>
              <button type="button" className="btn small" disabled={!canExport || !range || busy} onClick={() => download('/books/tally-expenses.xml', `galla-tally-expenses-${from}-to-${to}.xml`)} aria-label="Download Tally expense vouchers">⬇ Download XML</button>
            </div>
            <div className="stat stack">
              <div><strong>Tally file</strong><div className="muted">One sales voucher per day, and one credit note voucher per day with returns</div></div>
              <button type="button" className="btn small primary" disabled={!canExport || !range || busy} onClick={() => download('tally.xml', `tally-${from}-to-${to}.xml`)} aria-label="Download Tally file">⬇ Download Tally XML</button>
            </div>
          </div>
        </section>)}

      {tab === 'names' && (
        <section className="panel stack">
          <h3>Tally names</h3>
          <p className="muted">Create ledgers with exactly these names in Tally before importing, or change the names here to match yours. Your accountant should check the first file once.</p>
          <label>Company name in Tally <input value={company} maxLength={120} disabled={!canExport} onChange={(e) => setCompany(e.target.value)} placeholder="Leave empty to use the open company" /></label>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit,minmax(220px,1fr))', gap: 8 }}>
            {Object.keys(set.defaults).map((k) => (
              <label key={k}>{LEDGER[k] ?? k}<input value={ledgers[k] ?? ''} maxLength={80} disabled={!canExport} onChange={(e) => setLedgers({ ...ledgers, [k]: e.target.value })} /></label>))}
          </div>
          {canExport && <div className="row" style={{ gap: 8 }}><button type="button" className="btn primary" disabled={busy} onClick={saveSettings}>Save names</button><button type="button" className="btn" disabled={busy} onClick={() => setLedgers({ ...set.defaults })}>Use standard names</button></div>}
        </section>)}
    </div>
  )
}
