import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import { Table, type Column } from '../../components/ui/Table'

export type MenuProfitRow = {
  targetType: string; targetId: string; name: string; price?: string | null; cost?: string | null; margin?: string | null; quantity: string
  revenue: string; profit?: string | null; group: string; advice: string; suggestedPrice?: string | null; sellsBelowCost: boolean
}
type Report = { from: string; to: string; days: number; enoughData: boolean; averageMargin?: string | null; rows: MenuProfitRow[] }

const GROUPS: Record<string, { label: string; tag: string; hint: string }> = {
  STAR: { label: 'Star', tag: 'ok', hint: 'Popular and profitable' },
  WORKHORSE: { label: 'Workhorse', tag: 'info', hint: 'Popular, earns less' },
  PUZZLE: { label: 'Puzzle', tag: 'warn', hint: 'Profitable, few order it' },
  DOG: { label: 'Dog', tag: 'bad', hint: 'Few order it, earns little' },
  TOO_FEW: { label: 'Too few dishes', tag: '', hint: 'Not enough data to group' },
  COST_UNKNOWN: { label: 'Cost unknown', tag: '', hint: 'No recipe cost yet' },
  NO_SALES: { label: 'No sales', tag: '', hint: 'Not sold in this period' },
}
const money = (v?: string | null) => (v == null ? '—' : rupees(v))
const qty = (v: string) => String(Number(v))

/** Which dishes make money. Plain advice per dish; dishes without a recipe cost are listed, never guessed. */
export default function MenuProfit({ outlet }: { outlet: string }) {
  const [days, setDays] = useState('30'); const [rep, setRep] = useState<Report | null>(null); const [err, setErr] = useState<string | null>(null)
  const [pick, setPick] = useState<string>('ALL')
  useEffect(() => {
    setErr(null); setRep(null)
    api<Report>(`/inventory/reports/menu-profit?outletId=${outlet}&days=${days}`).then(setRep).catch((e) => setErr(e instanceof ApiError ? e.message : 'Could not load the report.'))
  }, [outlet, days])
  const rows = (rep?.rows ?? []).filter((r) => pick === 'ALL' || r.group === pick)
  const count = (g: string) => (rep?.rows ?? []).filter((r) => r.group === g).length
  const cols: Column<MenuProfitRow>[] = [
    { key: 'name', header: 'Dish', render: (r) => <span>{r.name}{r.sellsBelowCost && <span className="tag bad" style={{ marginLeft: 6 }}>Loss</span>}</span>, sortValue: (r) => r.name },
    { key: 'group', header: 'Group', render: (r) => <span className={`tag ${GROUPS[r.group]?.tag ?? ''}`} title={GROUPS[r.group]?.hint}>{GROUPS[r.group]?.label ?? r.group}</span>, sortValue: (r) => r.group },
    { key: 'qty', header: 'Sold', render: (r) => qty(r.quantity), sortValue: (r) => Number(r.quantity), numeric: true },
    { key: 'cost', header: 'Cost', render: (r) => money(r.cost), sortValue: (r) => Number(r.cost ?? -1), numeric: true },
    { key: 'margin', header: 'Margin each', render: (r) => money(r.margin), sortValue: (r) => Number(r.margin ?? -1e9), numeric: true },
    { key: 'profit', header: 'Profit', render: (r) => money(r.profit), sortValue: (r) => Number(r.profit ?? -1e9), numeric: true },
    { key: 'advice', header: 'What to do', render: (r) => <span>{r.advice}{r.suggestedPrice && <strong> New price: {rupees(r.suggestedPrice)}</strong>}</span> },
  ]
  return (
    <section className="stack" aria-label="Menu profit">
      <div className="row wrap">
        <label>Look at the last <select aria-label="Period" value={days} onChange={(e) => setDays(e.target.value)}>{['7', '30', '60', '90'].map((d) => <option key={d} value={d}>{d} days</option>)}</select></label>
      </div>
      {err && <div role="alert" className="alert">{err}</div>}
      {rep && !rep.enoughData && <p className="muted" role="status">Add recipes with stock costs to at least 4 dishes that sold in this period and Galla will group your menu into stars, workhorses, puzzles and dogs.</p>}
      {rep?.enoughData && rep.averageMargin != null && <p className="muted">Average margin per portion: <strong>{rupees(rep.averageMargin)}</strong>. Popular means selling at least 70% of an even share.</p>}
      {rep && <div className="row wrap" role="group" aria-label="Show">
        <button className={`btn small${pick === 'ALL' ? ' primary' : ''}`} aria-pressed={pick === 'ALL'} onClick={() => setPick('ALL')}>All ({rep.rows.length})</button>
        {Object.keys(GROUPS).filter((g) => count(g) > 0).map((g) => <button key={g} className={`btn small${pick === g ? ' primary' : ''}`} aria-pressed={pick === g} onClick={() => setPick(g)}>{GROUPS[g].label} ({count(g)})</button>)}
      </div>}
      {rep && <Table columns={cols} rows={rows} rowKey={(r) => `${r.targetType}:${r.targetId}`} pageSize={15} emptyMessage="No dishes in this group" />}
      <p className="muted">Margin is selling price minus recipe cost. Add-on prices are included in the selling price but not in the recipe cost, so margins can look slightly high. Profit here is before rent, salaries and tax.</p>
    </section>)
}
