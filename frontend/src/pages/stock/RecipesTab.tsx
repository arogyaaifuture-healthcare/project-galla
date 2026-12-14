import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'

type Unit = { code: string; name: string; family: string; factorToBase: string | null }
type Stock = { id: string; name: string; baseUnit: string; avgCost: string; avgCostKnown: boolean }
type Target = { targetType: string; targetId: string; name: string; parentName?: string | null; categoryName?: string | null; price: string; hasRecipe: boolean; inherits: boolean; ingredients: number }
type View = { version: number | null; inheritItemRecipe: boolean; portionFactor: string; lines: { stockItemId: string; quantity: string; unit: string; wastagePercent: string }[] }
type Draft = { stockItemId: string; quantity: string; unit: string; wastage: string }
type Missing = { coveragePercent: string | null; rows: { menuItemId: string; variantId?: string | null; name: string; reason: string; units: string; salesAmount: string }[] }

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const WHY: Record<string, string> = { NO_RECIPE: 'No recipe', RECIPE_EMPTY: 'Recipe has no ingredients', ITEM_NOT_TRACKED: 'Ingredients not tracked' }
const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
const kindLabel: Record<string, string> = { MENU_ITEM: 'Dish', VARIANT: 'Size', MODIFIER: 'Add-on' }

/** Recipes: what each dish uses, so stock comes off by itself when a bill is paid. */
export default function RecipesTab({ outlet, stock, units }: { outlet: string; stock: Stock[]; units: Unit[] }) {
  const [targets, setTargets] = useState<Target[]>([]); const [q, setQ] = useState(''); const [onlyNone, setOnlyNone] = useState(false)
  const [edit, setEdit] = useState<Target | null>(null); const [draft, setDraft] = useState<Draft[]>([]); const [inherit, setInherit] = useState(false); const [factor, setFactor] = useState('1')
  const [err, setErr] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [missing, setMissing] = useState<Missing | null>(null)

  const loadTargets = useCallback(() => api<Target[]>(`/inventory/recipes?outletId=${outlet}`).then((l) => setTargets(Array.isArray(l) ? l : [])).catch((e) => setErr(msg(e))), [outlet])
  const loadMissing = useCallback(() => {
    const to = new Date(); const from = new Date(); from.setDate(from.getDate() - 7)
    return api<Missing>(`/inventory/recipes/no-recipe?outletId=${outlet}&from=${iso(from)}&to=${iso(to)}`).then((m) => setMissing(m && Array.isArray(m.rows) ? m : null)).catch(() => setMissing(null))
  }, [outlet])
  useEffect(() => { void loadTargets(); void loadMissing() }, [loadTargets, loadMissing])

  const by = (id: string) => stock.find((s) => s.id === id)
  const unitsFor = (id: string) => { const b = units.find((u) => u.code === by(id)?.baseUnit); return units.filter((u) => b && u.family === b.family) }
  const factorOf = (code: string) => Number(units.find((u) => u.code === code)?.factorToBase ?? 1)

  async function open(t: Target) {
    setErr(null); setNote(null); setEdit(t)
    try {
      const v = await api<View>(`/inventory/recipes/${t.targetType}/${t.targetId}?outletId=${outlet}`)
      setDraft((v.lines ?? []).map((l) => ({ stockItemId: l.stockItemId, quantity: String(+l.quantity), unit: l.unit, wastage: String(+l.wastagePercent) })))
      setInherit(!!v.inheritItemRecipe); setFactor(String(+(v.portionFactor ?? 1)))
    } catch (e) { setErr(msg(e)) }
  }
  const set = (i: number, p: Partial<Draft>) => setDraft((d) => d.map((x, j) => (j === i ? { ...x, ...p } : x)))
  const addRow = () => { const s = stock[0]; if (s) setDraft((d) => [...d, { stockItemId: s.id, quantity: '', unit: s.baseUnit, wastage: '0' }]) }
  const lineCost = (d: Draft) => {
    const s = by(d.stockItemId); const w = Number(d.wastage) || 0
    if (!s || !Number(d.quantity) || w >= 100) return 0
    return Math.round(((Number(d.quantity) * factorOf(d.unit) * 100) / (100 - w)) * Number(s.avgCost) * 100) / 100
  }
  const cost = draft.reduce((n, d) => n + lineCost(d), 0)
  const complete = draft.every((d) => by(d.stockItemId)?.avgCostKnown)
  const price = Number(edit?.price ?? 0)

  async function save() {
    if (!edit) return
    setBusy(true); setErr(null)
    try {
      await api(`/inventory/recipes/${edit.targetType}/${edit.targetId}?outletId=${outlet}`, { method: 'PUT', body: JSON.stringify({ lines: draft.map((d) => ({ stockItemId: d.stockItemId, quantity: d.quantity, unit: d.unit, wastagePercent: d.wastage || '0' })), inheritItemRecipe: inherit, portionFactor: factor || '1' }) })
      setNote(`Saved the recipe for ${edit.name}. New sales use it from now on.`); setEdit(null); void loadTargets(); void loadMissing()
    } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }
  async function retry() {
    setBusy(true); setErr(null)
    try { const r = await api<{ processed: number }>(`/inventory/consumption/retry?outletId=${outlet}`, { method: 'POST', body: '{}' }); setNote(r.processed > 0 ? `Took stock off for ${r.processed} bill(s) that had been missed.` : 'No missed bills found.'); void loadMissing() } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }

  const shown = targets.filter((t) => (!onlyNone || !t.hasRecipe) && (!q.trim() || `${t.name} ${t.parentName ?? ''}`.toLowerCase().includes(q.trim().toLowerCase())))
  if (edit) return (
    <div className="stack" aria-label="Recipe editor">
      <div className="row between"><h3>{edit.parentName ? `${edit.parentName} — ${edit.name}` : edit.name}</h3><button className="btn" onClick={() => setEdit(null)}>Back</button></div>
      {err && <div role="alert" className="alert">{err}</div>}
      <p className="muted">Write what goes into <strong>one</strong> {kindLabel[edit.targetType]?.toLowerCase() ?? 'portion'}. Wastage is the share lost in trimming or cooking.</p>
      {edit.targetType === 'VARIANT' && (<label className="row"><input type="checkbox" checked={inherit} onChange={(e) => setInherit(e.target.checked)} /> Use the dish's recipe{inherit && <> × <input aria-label="Portion factor" style={{ width: 70 }} inputMode="decimal" value={factor} onChange={(e) => setFactor(e.target.value)} /></>}</label>)}
      {draft.length === 0 ? <p className="muted">No ingredients yet.</p> : (
        <table className="table"><thead><tr><th>Ingredient</th><th>Quantity</th><th>Unit</th><th>Wastage %</th><th>Cost</th><th></th></tr></thead><tbody>{draft.map((d, i) => (
          <tr key={i}>
            <td><select aria-label="Ingredient" value={d.stockItemId} onChange={(e) => set(i, { stockItemId: e.target.value, unit: by(e.target.value)?.baseUnit ?? d.unit })}>{stock.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</select></td>
            <td><input aria-label="Quantity" inputMode="decimal" style={{ width: 80 }} value={d.quantity} onChange={(e) => set(i, { quantity: e.target.value })} /></td>
            <td><select aria-label="Unit" value={d.unit} onChange={(e) => set(i, { unit: e.target.value })}>{unitsFor(d.stockItemId).filter((u) => u.family !== 'PACK').map((u) => <option key={u.code} value={u.code}>{u.code}</option>)}</select></td>
            <td><input aria-label="Wastage percent" inputMode="decimal" style={{ width: 60 }} value={d.wastage} onChange={(e) => set(i, { wastage: e.target.value })} /></td>
            <td>{rupees(lineCost(d).toFixed(2))}</td>
            <td><button className="btn" aria-label="Remove ingredient" onClick={() => setDraft((x) => x.filter((_, j) => j !== i))}>Remove</button></td>
          </tr>))}</tbody></table>)}
      <div className="row between wrap">
        <button className="btn" onClick={addRow} disabled={stock.length === 0}>Add ingredient</button>
        <p aria-live="polite">Cost {rupees(cost.toFixed(2))}{!complete && ' (some ingredients have no price yet)'}{price > 0 && !inherit ? ` · ${((cost * 100) / price).toFixed(1)}% of the ${rupees(edit.price)} price` : ''}</p>
      </div>
      <div className="row"><button className="btn primary" disabled={busy} onClick={save}>{draft.length === 0 && !inherit ? 'Remove recipe' : 'Save recipe'}</button></div>
    </div>)

  return (
    <div className="stack" aria-label="Recipes">
      {err && <div role="alert" className="alert">{err}</div>}{note && <p role="status" className="ok">{note}</p>}
      <p className="muted">With a recipe, stock comes off by itself when a bill is paid, and goes back if the bill is voided or a refund is marked "put back in stock". Dishes without a recipe never block billing.</p>
      <div className="row wrap"><input aria-label="Search dishes" placeholder="Search dishes" value={q} onChange={(e) => setQ(e.target.value)} /><label className="row"><input type="checkbox" checked={onlyNone} onChange={(e) => setOnlyNone(e.target.checked)} /> Only without a recipe</label></div>
      {shown.length === 0 ? <p className="muted">{targets.length === 0 ? 'Add dishes to your menu first.' : 'Nothing matches.'}</p> : (
        <table className="table"><thead><tr><th>Dish</th><th>Type</th><th>Price</th><th>Recipe</th><th></th></tr></thead><tbody>{shown.map((t) => (
          <tr key={`${t.targetType}${t.targetId}`}><td>{t.parentName ? `${t.parentName} — ${t.name}` : t.name}</td><td>{kindLabel[t.targetType] ?? t.targetType}</td><td>{rupees(t.price)}</td>
            <td>{t.inherits ? 'Uses dish recipe' : t.hasRecipe ? `${t.ingredients} ingredients` : <span className="muted">None</span>}</td>
            <td><button className="btn" onClick={() => open(t)}>{t.hasRecipe ? 'Edit recipe' : 'Add recipe'}</button></td></tr>))}</tbody></table>)}
      <h3>Sold without a recipe (last 7 days)</h3>
      {missing && missing.coveragePercent != null && <p className="muted">{missing.coveragePercent}% of sales value was covered by recipes.</p>}
      {!missing || missing.rows.length === 0 ? <p className="muted">Nothing missed.</p> : (
        <table className="table"><thead><tr><th>Dish</th><th>Why</th><th>Sold</th><th>Sales</th></tr></thead><tbody>{missing.rows.map((m, i) => <tr key={i}><td>{m.name}</td><td>{WHY[m.reason] ?? m.reason}</td><td>{+m.units}</td><td>{rupees(m.salesAmount)}</td></tr>)}</tbody></table>)}
      <div className="row"><button className="btn" disabled={busy} onClick={retry}>Check for bills with no stock taken off</button></div>
    </div>)
}
