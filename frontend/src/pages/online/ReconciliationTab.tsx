import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, apiBlob, ApiError } from '../../lib/api'
import { day, rupees } from '../../lib/format'
import { platformLabel, statusLabel, type Account, type Payout, type Report, type ReportRow } from './model'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')
const iso = (d: Date) => d.toLocaleDateString('en-CA')
const money = (v?: string | null) => (v == null ? '—' : Number(v) < 0 ? '-' + rupees(String(Math.abs(Number(v)))) : rupees(v))

function SettlementRow({ row, onSaved, onError }: { row: ReportRow; onSaved: () => void; onError: (m: string) => void }) {
  const [open, setOpen] = useState(false); const [busy, setBusy] = useState(false)
  async function save(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); const body: Record<string, string> = {}
    for (const k of ['commissionPercent', 'commissionAmount', 'settlementAmount']) { const v = String(f.get(k) ?? '').trim(); if (v) body[k] = v }
    if (Object.keys(body).length === 0) { onError('Enter at least one figure.'); return }
    setBusy(true)
    try { await api(`/integrations/orders/${row.id}/settlement`, { method: 'PATCH', body: JSON.stringify(body) }); setOpen(false); onSaved() } catch (err) { onError(msg(err)) } finally { setBusy(false) }
  }
  return <>
    <tr><td>{row.externalOrderId}</td><td>{day(row.businessDate)}</td><td>{statusLabel(row.status)}</td><td>{money(row.platformTotal)}</td><td>{money(row.gallaBillTotal)}</td>
      <td>{row.commissionPercent ? row.commissionPercent + '%' : '—'}</td><td>{money(row.commissionAmount)}</td>
      <td className={row.status === 'HANDED_OVER' && !row.settlementAmount ? 'online-warn' : ''}>{money(row.settlementAmount)}</td>
      <td><button className="btn" aria-label={`Enter settlement for ${row.externalOrderId}`} onClick={() => setOpen(!open)}>{open ? 'Close' : 'Enter'}</button></td></tr>
    {open && <tr><td colSpan={9}><form className="online-actions" onSubmit={(e) => void save(e)} aria-label={`Settlement for ${row.externalOrderId}`}>
      <label>Commission %<input name="commissionPercent" inputMode="decimal" pattern="\d{1,3}(\.\d{1,2})?" defaultValue={row.commissionPercent ?? ''} /></label>
      <label>Commission amount<input name="commissionAmount" inputMode="decimal" pattern="\d{1,10}(\.\d{1,2})?" defaultValue={row.commissionAmount ?? ''} /></label>
      <label>Settlement amount<input name="settlementAmount" inputMode="decimal" pattern="\d{1,10}(\.\d{1,2})?" defaultValue={row.settlementAmount ?? ''} /></label>
      <button className="btn primary" disabled={busy}>Save</button></form></td></tr>}
  </>
}

/** Reconciliation: what the platform said it owes for handed-over orders, against the payouts the restaurant received. Galla only adds up what it is told. */
export default function ReconciliationTab() {
  const [accounts, setAccounts] = useState<Account[] | null>(null); const [accountId, setAccountId] = useState('')
  const [from, setFrom] = useState(() => iso(new Date(Date.now() - 6 * 86_400_000))); const [to, setTo] = useState(() => iso(new Date()))
  const [report, setReport] = useState<Report | null>(null); const [payouts, setPayouts] = useState<Payout[]>([])
  const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)

  useEffect(() => { api<Account[]>('/integrations/accounts').then((l) => { setAccounts(l); if (l[0]?.id) setAccountId(l[0].id) }).catch((e) => setError(msg(e))) }, [])
  const q = `accountId=${encodeURIComponent(accountId)}&from=${from}&to=${to}`
  const load = useCallback(async () => {
    if (!accountId) return
    try { const [r, p] = await Promise.all([api<Report>('/integrations/reconciliation?' + q), api<Payout[]>('/integrations/payouts?accountId=' + encodeURIComponent(accountId))]); setReport(r); setPayouts(p); setError(null) }
    catch (e) { setError(msg(e)); setReport(null) }
  }, [accountId, q])
  useEffect(() => { void load() }, [load])

  async function csv() {
    try { const blob = await apiBlob('/integrations/reconciliation/csv?' + q); const url = URL.createObjectURL(blob); const a = document.createElement('a'); a.href = url; a.download = `online-reconciliation-${from}-to-${to}.csv`; a.click(); URL.revokeObjectURL(url) }
    catch (e) { setError(msg(e)) }
  }
  async function addPayout(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const form = e.currentTarget; const f = new FormData(form); setBusy(true); setOk(null)
    try {
      await api('/integrations/payouts', { method: 'POST', body: JSON.stringify({ accountId, periodFrom: String(f.get('periodFrom')), periodTo: String(f.get('periodTo')), amountReceived: String(f.get('amountReceived')).trim(), reference: String(f.get('reference') ?? '').trim() || null, notes: String(f.get('notes') ?? '').trim() || null }) })
      form.reset(); setOk('Payout saved.'); await load()
    } catch (err) { setError(msg(err)) } finally { setBusy(false) }
  }
  const diff = Number(report?.difference ?? 0)

  return (
    <section className="panel stack" aria-label="Reconciliation">
      <h2>Reconciliation</h2>
      <details className="online-note"><summary><strong>What is reconciliation?</strong></summary><p>Platforms pay you later, in batches. Reconciliation puts two lists side by side for the dates you pick: what the orders say you should receive, and the payouts you typed in as received. The difference shows what may be missing, so you can ask the platform about it. Galla does not calculate the platform's commission.</p></details>
      <p className="muted">Compare what a platform says it owes you for handed-over orders with the payouts you actually received. Galla only adds up the figures you or the platform gave it: it does not work out commission and does not explain a difference.</p>
      {error && <div role="alert" className="alert">{error}</div>}
      {ok && <p role="status">{ok}</p>}
      {accounts && accounts.length === 0 && <p className="muted">No platform store is set up yet. Add one under “Platform stores” first.</p>}
      {accounts && accounts.length > 0 && <div className="online-actions">
        <label>Platform store<select value={accountId} onChange={(e) => setAccountId(e.target.value)}>{accounts.map((a) => <option key={a.id} value={a.id}>{platformLabel(a.provider)} · {a.displayName}</option>)}</select></label>
        <label>From<input type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>To<input type="date" value={to} min={from} onChange={(e) => setTo(e.target.value)} /></label>
        <button className="btn" disabled={!report} onClick={() => void csv()}>Download CSV</button>
      </div>}
      {report && <>
        <div className="online-tiles" role="group" aria-label="Summary">
          <div className="online-tile"><span>Expected</span><strong>{money(report.expected)}</strong><small>settlement of {report.handedOver ?? 0} handed-over order{report.handedOver === 1 ? '' : 's'}</small></div>
          <div className="online-tile"><span>Received</span><strong>{money(report.received)}</strong><small>{report.payoutCount ?? 0} payout{report.payoutCount === 1 ? '' : 's'} inside these dates</small></div>
          <div className={'online-tile' + (diff < 0 ? ' bad' : '')}><span>Difference</span><strong>{money(report.difference)}</strong><small>received minus expected</small></div>
        </div>
        {(report.handedOverWithoutSettlement ?? 0) > 0 && <div role="alert" className="alert">{report.handedOverWithoutSettlement} handed-over order{report.handedOverWithoutSettlement === 1 ? ' has' : 's have'} no settlement amount yet, so {report.handedOverWithoutSettlement === 1 ? 'it is' : 'they are'} not in “Expected”. Enter the figure below.</div>}
        <h3>Online orders ({report.orders?.length ?? 0})</h3>
        {(report.orders?.length ?? 0) === 0 ? <p className="muted">No accepted online orders in these dates.</p> :
          <table className="grid"><thead><tr><th>Order</th><th>Date</th><th>Status</th><th>Platform total</th><th>Galla bill</th><th>Commission %</th><th>Commission</th><th>Settlement</th><th /></tr></thead>
            <tbody>{report.orders!.map((r) => <SettlementRow key={r.id} row={r} onSaved={() => { setOk('Saved.'); void load() }} onError={setError} />)}</tbody></table>}
        <h3>Entered by hand for this store ({report.manualOrders?.length ?? 0})</h3>
        <p className="muted">Partner orders typed in manually under the same name as this store. They are not in the inbox, so they are listed here and not in “Expected”.</p>
        {(report.manualOrders?.length ?? 0) > 0 && <table className="grid"><thead><tr><th>Platform order id</th><th>Date</th><th>Galla bill</th></tr></thead>
          <tbody>{report.manualOrders!.map((m, i) => <tr key={i}><td>{m.externalRef ?? '—'}</td><td>{day(m.businessDate)}</td><td>{money(m.gallaBillTotal)}</td></tr>)}</tbody>
          <tfoot><tr><td colSpan={2}>Total</td><td>{money(report.manualTotal)}</td></tr></tfoot></table>}
      </>}
      {accountId && <>
        <h3>Payouts received</h3>
        <p className="muted">Enter each payout the platform sent you, for the period it covers. A payout counts in the report only when its whole period is inside the dates above.</p>
        <form onSubmit={(e) => void addPayout(e)} className="inline" aria-label="Add payout">
          <label>Period from<input name="periodFrom" type="date" required /></label><label>Period to<input name="periodTo" type="date" required /></label>
          <label>Amount received<input name="amountReceived" inputMode="decimal" required pattern="\d{1,10}(\.\d{1,2})?" /></label>
          <label>Reference<input name="reference" maxLength={200} placeholder="e.g. bank reference" /></label><label>Notes<input name="notes" maxLength={500} /></label>
          <button className="btn primary" disabled={busy}>Save payout</button>
        </form>
        {payouts.length > 0 && <table className="grid"><thead><tr><th>Period</th><th>Amount</th><th>Reference</th><th>Notes</th></tr></thead>
          <tbody>{payouts.map((p) => <tr key={p.id}><td>{day(p.periodFrom)} – {day(p.periodTo)}</td><td>{money(p.amountReceived)}</td><td>{p.reference ?? '—'}</td><td>{p.notes ?? '—'}</td></tr>)}</tbody></table>}
      </>}
    </section>
  )
}
