import { useEffect, useState } from 'react'
import { api, apiBlob, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'

type Rate = { ratePercent: string; taxable: string; cgst: string; sgst: string; igst: string; otherTax: string; tax: string }
type B2b = { date: string; billNumber: string; buyerGstin: string; buyerName: string; placeOfSupply: string; taxable: string; tax: string; total: string }
type Hsn = { hsn: string; ratePercent: string; quantity: string; taxable: string; tax: string }
type Gst = { from: string; to: string; gstin: string; b2cByRate: Rate[]; b2b: B2b[]; hsn: Hsn[]; creditNotes: { count: number; taxable: string; tax: string; total: string }; totalTaxable: string; totalTax: string }
type Method = { method: string; payments: number; collected: string; tips: string; refunded: string; net: string }
type Pay = { from: string; to: string; methods: Method[]; totalCollected: string; totalTips: string; totalRefunded: string }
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
    try { save(await apiBlob(`/accounting/export/${path}?${q}`), name); setOk(`Downloaded ${name}.`) } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }
  const saveSettings = async () => {
    setBusy(true); setErr(null); setOk(null)
    try { loadSettings(await api<Settings>('/accounting/settings', { method: 'PUT', body: JSON.stringify({ companyName: company.trim(), ledgers }) })); setOk('Tally names saved.') } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }

  if (err && !set) return <section className="panel stack"><h2>Accounting</h2><div role="alert" className="alert">{err}</div></section>
  if (!set || !outlet) return <p role="status" className="muted">Loading…</p>
  return (
    <div className="stack">
      <section className="panel stack">
        <h2>Accounting</h2>
        <p className="muted">Reports and files for your accountant. These are working papers built from your bills, not a GST return. Please have your accountant check them before filing.</p>
        <div className="row" style={{ flexWrap: 'wrap', gap: 8, alignItems: 'flex-end' }}>
          <label>From <input type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} /></label>
          <label>To <input type="date" value={to} min={from} onChange={(e) => setTo(e.target.value)} /></label>
          <button type="button" className="ghost" onClick={() => preset('today')}>Today</button>
          <button type="button" className="ghost" onClick={() => preset('yesterday')}>Yesterday</button>
          <button type="button" className="ghost" onClick={() => preset('month')}>This month</button>
          <button type="button" className="ghost" onClick={() => preset('last')}>Last month</button>
        </div>
        {!range && <div role="alert" className="alert">The start date must not be after the end date.</div>}
        {err && <div role="alert" className="alert">{err}</div>}
        {ok && <div role="status" className="banner">{ok}</div>}
      </section>

      {gst && pay && (
        <section className="panel stack" aria-label="Summary">
          <h3>Summary</h3>
          <p>Taxable sales <strong>{rupees(gst.totalTaxable)}</strong> · Tax <strong>{rupees(gst.totalTax)}</strong> · Collected <strong>{rupees(pay.totalCollected)}</strong> · Refunded <strong>{rupees(pay.totalRefunded)}</strong>{gst.gstin ? <> · GSTIN {gst.gstin}</> : null}</p>
          <table className="table"><caption className="muted">GST by tax rate (bills without a GSTIN)</caption><thead><tr><th>Rate</th><th>Taxable</th><th>CGST</th><th>SGST</th><th>IGST</th><th>Tax</th></tr></thead>
            <tbody>{gst.b2cByRate.length === 0 ? <tr><td colSpan={6} className="muted">No sales in these dates.</td></tr> : gst.b2cByRate.map((r) => <tr key={r.ratePercent}><td>{r.ratePercent}%</td><td>{rupees(r.taxable)}</td><td>{rupees(r.cgst)}</td><td>{rupees(r.sgst)}</td><td>{rupees(r.igst)}</td><td>{rupees(r.tax)}</td></tr>)}</tbody></table>
          {gst.b2b.length > 0 && <p className="muted">{gst.b2b.length} business invoice{gst.b2b.length === 1 ? '' : 's'} with a customer GSTIN are listed in the GST summary download.</p>}
          {gst.creditNotes.count > 0 && <p className="muted">{gst.creditNotes.count} credit note{gst.creditNotes.count === 1 ? '' : 's'} worth {rupees(gst.creditNotes.total)} in these dates.</p>}
          <table className="table"><caption className="muted">Payments</caption><thead><tr><th>Method</th><th>Payments</th><th>Collected</th><th>Tips</th><th>Refunded</th><th>Net</th></tr></thead>
            <tbody>{pay.methods.length === 0 ? <tr><td colSpan={6} className="muted">No payments in these dates.</td></tr> : pay.methods.map((m) => <tr key={m.method}><td>{METHOD[m.method] ?? m.method}</td><td>{m.payments}</td><td>{rupees(m.collected)}</td><td>{rupees(m.tips)}</td><td>{rupees(m.refunded)}</td><td>{rupees(m.net)}</td></tr>)}</tbody></table>
        </section>
      )}

      <section className="panel stack">
        <h3>Download for your accountant</h3>
        {!canExport && <p className="muted">Downloads are for the owner and the accountant. You can look at the summary above.</p>}
        <ul className="plain" style={{ display: 'grid', gap: 8 }}>
          {REPORTS.map(([k, label, hint]) => (
            <li key={k} className="row" style={{ justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
              <span><strong>{label}</strong><br /><span className="muted">{hint}</span></span>
              <button type="button" disabled={!canExport || !range || busy} onClick={() => download(`${k}.csv`, `${k}-${from}-to-${to}.csv`)} aria-label={`Download ${label} (CSV)`}>Download CSV</button>
            </li>))}
          <li className="row" style={{ justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
            <span><strong>Tally file</strong><br /><span className="muted">One sales voucher per day, and one credit note voucher per day with returns</span></span>
            <button type="button" disabled={!canExport || !range || busy} onClick={() => download('tally.xml', `tally-${from}-to-${to}.xml`)} aria-label="Download Tally file">Download Tally XML</button>
          </li>
        </ul>
      </section>

      <section className="panel stack">
        <h3>Tally names</h3>
        <p className="muted">Create ledgers with exactly these names in Tally before importing, or change the names here to match yours. Your accountant should check the first file once.</p>
        <label>Company name in Tally <input value={company} maxLength={120} disabled={!canExport} onChange={(e) => setCompany(e.target.value)} placeholder="Leave empty to use the open company" /></label>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit,minmax(220px,1fr))', gap: 8 }}>
          {Object.keys(set.defaults).map((k) => (
            <label key={k}>{LEDGER[k] ?? k}<input value={ledgers[k] ?? ''} maxLength={80} disabled={!canExport} onChange={(e) => setLedgers({ ...ledgers, [k]: e.target.value })} /></label>))}
        </div>
        {canExport && <div className="row" style={{ gap: 8 }}><button type="button" disabled={busy} onClick={saveSettings}>Save names</button><button type="button" className="ghost" disabled={busy} onClick={() => setLedgers({ ...set.defaults })}>Use standard names</button></div>}
      </section>
    </div>
  )
}
