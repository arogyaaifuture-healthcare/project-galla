import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import MenuProfit from './MenuProfit'
import PriceAlerts from './PriceAlerts'
import VarianceReport from './VarianceReport'
import { Pager, usePaged } from '../../components/ui/Pager'

type Kind = 'valuation' | 'wastage' | 'consumption' | 'purchases' | 'dead-stock' | 'food-cost' | 'menu-profit' | 'price-alerts' | 'variance'
type Stock = { name: string; baseUnit: string; onHand: string; avgCost: string; value?: string | null }
type Cell = string | number | null | undefined
const TITLES: Record<Kind, string> = { valuation: 'Stock value now', wastage: 'Wastage', consumption: 'Used in sales', purchases: 'Purchases', 'dead-stock': 'Not moving', 'food-cost': 'Food cost', 'menu-profit': 'Menu profit', 'price-alerts': 'Price and margin alerts', variance: 'Stock variance' }
const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`

/** CSV cell: quotes, and a leading ' so a spreadsheet never runs a formula from our data. */
export const csvCell = (v: Cell) => { let s = v == null ? '' : String(v); if (/^[=+\-@\t\r]/.test(s)) s = `'${s}`; return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s }
export const toCsv = (head: string[], rows: Cell[][]) => [head, ...rows].map((r) => r.map(csvCell).join(',')).join('\n')

/** Stock reports with a CSV download. */
export default function ReportsTab({ outlet, stock }: { outlet: string; stock: Stock[] }) {
  const [kind, setKind] = useState<Kind>('valuation'); const [days, setDays] = useState('30')
  const [from, setFrom] = useState(() => { const d = new Date(); d.setDate(d.getDate() - 30); return iso(d) }); const [to, setTo] = useState(() => iso(new Date()))
  const [head, setHead] = useState<string[]>([]); const [rows, setRows] = useState<Cell[][]>([]); const [err, setErr] = useState<string | null>(null)
  useEffect(() => {
    setErr(null)
    if (kind === 'menu-profit' || kind === 'price-alerts' || kind === 'variance') return
    if (kind === 'valuation') { setHead(['Item', 'On hand', 'Unit', 'Average cost', 'Value']); setRows(stock.map((s) => [s.name, +s.onHand, s.baseUnit, s.avgCost, s.value ?? ''])); return }
    if (kind === 'food-cost') {
      api<Record<string, Cell>[]>(`/inventory/reports/food-cost?outletId=${outlet}`).then((r) => {
        setHead(['Dish', 'Price', 'Cost', 'Food cost %', 'Prices known']); setRows((Array.isArray(r) ? r : []).map((x) => [x.parentName ? `${x.parentName} – ${x.name}` : x.name, x.price, x.cost, x.foodCostPercent == null ? '' : `${x.foodCostPercent}%`, x.costComplete ? 'Yes' : 'Some missing']))
      }).catch((e) => setErr(e instanceof ApiError ? e.message : 'Could not load the report.'))
      return
    }
    const q = kind === 'dead-stock' ? `days=${days}` : `from=${from}&to=${to}`
    api<Record<string, Cell>[]>(`/inventory/reports/${kind}?outletId=${outlet}&${q}`).then((r) => {
      const l = Array.isArray(r) ? r : []
      if (kind === 'wastage') { setHead(['Reason', 'Item', 'Quantity', 'Unit', 'Value']); setRows(l.map((x) => [x.reasonCode, x.itemName, x.quantity, x.baseUnit, x.value])) }
      else if (kind === 'consumption') { setHead(['Item', 'Quantity', 'Unit', 'Cost']); setRows(l.map((x) => [x.itemName, x.quantity, x.baseUnit, x.value])) }
      else if (kind === 'purchases') { setHead(['Receipt', 'Vendor', 'Invoice', 'Invoice date', 'Status', 'Items', 'Tax', 'Total']); setRows(l.map((x) => [x.grnNumber, x.vendorName, x.invoiceNumber, x.invoiceDate, x.status, x.subtotal, x.tax, x.total])) }
      else { setHead(['Item', 'On hand', 'Unit', 'Value', 'Last used']); setRows(l.map((x) => [x.itemName, x.onHand, x.baseUnit, x.value, x.lastOutflow ? String(x.lastOutflow).slice(0, 10) : 'Never'])) }
    }).catch((e) => setErr(e instanceof ApiError ? e.message : 'Could not load the report.'))
  }, [kind, outlet, from, to, days, stock])
  const paged = usePaged(rows, 25)
  function download() {
    const url = URL.createObjectURL(new Blob([toCsv(head, rows)], { type: 'text/csv;charset=utf-8' }))
    const a = document.createElement('a'); a.href = url; a.download = `${kind}-${iso(new Date())}.csv`; a.click(); URL.revokeObjectURL(url)
  }
  const money = (h: string, v: Cell) => (['Value', 'Cost', 'Price', 'Average cost', 'Items', 'Tax', 'Total'].includes(h) && v !== '' && v != null && !Number.isNaN(Number(v)) ? rupees(String(v)) : v)
  return (
    <div className="stack" aria-label="Stock reports">
      <nav className="row wrap" aria-label="Report">{(Object.keys(TITLES) as Kind[]).map((k) => <button key={k} className={`btn${kind === k ? ' primary' : ''}`} aria-pressed={kind === k} onClick={() => setKind(k)}>{TITLES[k]}</button>)}</nav>
      {kind === 'menu-profit' ? <MenuProfit outlet={outlet} /> : kind === 'price-alerts' ? <PriceAlerts outlet={outlet} /> : kind === 'variance' ? <VarianceReport outlet={outlet} /> : <>
      {kind === 'dead-stock' ? <label>Not used for at least <select aria-label="Days" value={days} onChange={(e) => setDays(e.target.value)}>{['14', '30', '60', '90'].map((d) => <option key={d} value={d}>{d} days</option>)}</select></label>
        : kind !== 'valuation' && kind !== 'food-cost' && <div className="row wrap"><label>From <input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label><label>To <input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label></div>}
      {err && <div role="alert" className="alert">{err}</div>}
      {rows.length === 0 ? <p className="muted">Nothing to show.</p> : <table className="table"><thead><tr>{head.map((h) => <th key={h}>{h}</th>)}</tr></thead><tbody>{paged.slice.map((r, i) => <tr key={i}>{r.map((c, j) => <td key={j}>{money(head[j], c)}</td>)}</tr>)}</tbody></table>}
      <Pager p={paged} />
      <div><button className="btn" disabled={rows.length === 0} onClick={download}>Download CSV</button></div>
      </>}
    </div>)
}
