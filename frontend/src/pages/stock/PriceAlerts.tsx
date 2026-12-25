import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import { Table } from '../../components/ui/Table'

type Rise = { stockItemId: string; name: string; perUnit: string; previousPrice: string; latestPrice: string; changePercent: string; boughtOn: string; dishes: string[] }
type Low = { targetType: string; targetId: string; name: string; price: string; cost: string; marginPercent: string }
type Report = { days: number; minMargin: string; priceRises: Rise[]; lowMargin: Low[] }
const KEY = 'galla.minMargin'
const saved = () => { try { const v = Number(localStorage.getItem(KEY)); return v >= 1 && v <= 99 ? String(v) : '60' } catch { return '60' } }

/** Which supplier prices went up, which dishes it affects, and which dishes earn less than the margin you chose. */
export default function PriceAlerts({ outlet }: { outlet: string }) {
  const [days, setDays] = useState('30'); const [min, setMin] = useState(saved); const [rep, setRep] = useState<Report | null>(null); const [err, setErr] = useState<string | null>(null)
  useEffect(() => {
    const m = Math.max(1, Math.min(99, Number(min) || 60))
    setErr(null)
    api<Report>(`/inventory/reports/price-alerts?outletId=${outlet}&days=${days}&minMargin=${m}`).then(setRep).catch((e) => setErr(e instanceof ApiError ? e.message : 'Could not load the report.'))
  }, [outlet, days, min])
  const pick = (v: string) => { setMin(v); try { localStorage.setItem(KEY, v) } catch { /* the choice just is not remembered */ } }
  return (
    <section className="stack" aria-label="Price and margin alerts">
      <div className="row wrap">
        <label>Prices that rose in the last <select aria-label="Period" value={days} onChange={(e) => setDays(e.target.value)}>{['7', '30', '60', '90'].map((d) => <option key={d} value={d}>{d} days</option>)}</select></label>
        <label>Warn me when a dish earns less than (% of its price)<input aria-label="Lowest margin" type="number" min={1} max={99} value={min} onChange={(e) => pick(e.target.value)} /></label>
      </div>
      {err && <div role="alert" className="alert">{err}</div>}
      {rep && <>
        <h3>Prices that went up ({rep.priceRises.length})</h3>
        <Table<Rise> rows={rep.priceRises} rowKey={(r) => r.stockItemId} pageSize={10} emptyMessage="No supplier price rose by 5% or more in this period."
          columns={[
            { key: 'name', header: 'Ingredient', render: (r) => <strong>{r.name}</strong>, sortValue: (r) => r.name.toLowerCase() },
            { key: 'was', header: 'Was', numeric: true, render: (r) => `${rupees(r.previousPrice)} / ${r.perUnit}` },
            { key: 'now', header: 'Now', numeric: true, render: (r) => `${rupees(r.latestPrice)} / ${r.perUnit}` },
            { key: 'chg', header: 'Rise', numeric: true, render: (r) => <span className="tag bad">+{r.changePercent}%</span>, sortValue: (r) => Number(r.changePercent) },
            { key: 'on', header: 'Bought on', render: (r) => r.boughtOn },
            { key: 'dishes', header: 'Dishes using it', render: (r) => r.dishes.length ? r.dishes.join(', ') : <span className="muted">No recipe uses it</span> },
          ]} />
        <h3>Dishes below {rep.minMargin}% margin ({rep.lowMargin.length})</h3>
        <Table<Low> rows={rep.lowMargin} rowKey={(r) => r.targetType + r.targetId} pageSize={10} emptyMessage="Every dish with a full recipe cost earns at least this margin."
          columns={[
            { key: 'name', header: 'Dish', render: (r) => <strong>{r.name}</strong>, sortValue: (r) => r.name.toLowerCase() },
            { key: 'price', header: 'Price', numeric: true, render: (r) => rupees(r.price), sortValue: (r) => Number(r.price) },
            { key: 'cost', header: 'Recipe cost', numeric: true, render: (r) => rupees(r.cost), sortValue: (r) => Number(r.cost) },
            { key: 'm', header: 'Margin', numeric: true, render: (r) => <span className={'tag ' + (Number(r.marginPercent) < 30 ? 'bad' : 'warn')}>{r.marginPercent}%</span>, sortValue: (r) => Number(r.marginPercent) },
          ]} />
        <p className="muted">A price counts as risen when the latest purchase cost 5% or more than the purchase before it. Margin is price less recipe cost, as a share of the price. Only dishes whose every ingredient has a known cost are shown. Check the price or the portion before the next menu update.</p>
      </>}
    </section>)
}
