import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { DAYS, ORDER_TYPES, effect, orderTypeLabel, overlapText, type Check, type Overlap, type Rule } from './model'
import './pricing.css'

type Named = { id: string; name: string }
type Item = Named & { categoryId?: string }
type Variant = Named
type Scope = 'ITEM' | 'VARIANT' | 'CATEGORY'
type Floor = Named & { areaId: string }
type Action = 'PRICE_OVERRIDE' | 'PERCENT_OFF' | 'PERCENT_MORE'
const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')

type Draft = {
  name: string; scope: Scope; itemId: string; variantId: string; categoryId: string; action: Action; value: string
  days: number[]; start: string; end: string; types: string[]; from: string; to: string; priority: string; active: boolean; areas: string[]; tables: string[]
}
const blank = (): Draft => ({ name: '', scope: 'ITEM', itemId: '', variantId: '', categoryId: '', action: 'PRICE_OVERRIDE', value: '', days: [1, 2, 3, 4, 5, 6, 7], start: '17:00', end: '19:00', types: ['DINE_IN', 'TAKEAWAY', 'DELIVERY'], from: '', to: '', priority: '0', active: true, areas: [], tables: [] })

function toBody(d: Draft) {
  return {
    name: d.name.trim(), scopeType: d.scope, menuItemId: d.scope === 'ITEM' ? d.itemId : null, variantId: d.scope === 'VARIANT' ? d.variantId : null, categoryId: d.scope === 'CATEGORY' ? d.categoryId : null,
    weekdays: d.days, startTime: d.start, endTime: d.end, validFrom: d.from || null, validTo: d.to || null, orderTypes: d.types, action: d.action,
    price: d.action === 'PRICE_OVERRIDE' ? d.value.trim() : null, percentOff: d.action === 'PERCENT_OFF' ? d.value.trim() : null, percentMore: d.action === 'PERCENT_MORE' ? d.value.trim() : null,
    priority: Number(d.priority || 0), active: d.active, areaIds: d.areas, tableIds: d.tables,
  }
}

/** The form values of an existing rule, for editing it and for switching it on or off without changing anything else. */
function draftOf(r: Rule): Draft {
  return { name: r.name, scope: r.scopeType as Scope, itemId: r.menuItemId ?? '', variantId: r.variantId ?? '', categoryId: r.categoryId ?? '', action: r.action as Action,
    value: (r.action === 'PRICE_OVERRIDE' ? r.price : r.action === 'PERCENT_MORE' ? r.percentMore : r.percentOff) ?? '', days: [...r.weekdays], start: r.startTime, end: r.endTime, types: [...r.orderTypes],
    from: r.validFrom ?? '', to: r.validTo ?? '', priority: String(r.priority), active: r.active, areas: [...(r.areaIds ?? [])], tables: [...(r.tableIds ?? [])] }
}

const localNow = () => { const d = new Date(); d.setMinutes(d.getMinutes() - d.getTimezoneOffset()); return d.toISOString().slice(0, 16) }

/** "What is the price of this item on that day and time?" The server works it out with the same rules it uses for a real order, and nothing is saved. */
function Tester({ outlet, items, floor }: { outlet: string | null; items: Item[]; floor: Floor[] }) {
  const [item, setItem] = useState(''); const [variant, setVariant] = useState(''); const [variants, setVariants] = useState<Variant[]>([])
  const [type, setType] = useState('DINE_IN'); const [table, setTable] = useState(''); const [at, setAt] = useState(localNow)
  const [result, setResult] = useState<Check | null>(null); const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  function pickItem(id: string) {
    setItem(id); setVariant(''); setResult(null); setVariants([])
    if (id) api<Variant[]>(`/menu/items/${id}/variants`).then(setVariants).catch(() => setVariants([]))
  }
  async function check(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null); setResult(null)
    try {
      const q = new URLSearchParams({ outletId: outlet ?? '', menuItemId: item, orderType: type, at }); if (variant) q.set('variantId', variant); if (table && type === 'DINE_IN') q.set('tableId', table)
      setResult(await api<Check>('/price-rules/check?' + q.toString()))
    } catch (err) { setError(msg(err)) } finally { setBusy(false) }
  }
  return (
    <form className="panel stack" onSubmit={(e) => void check(e)} aria-label="Price tester">
      <h3>Test a price</h3>
      <p className="muted">Pick an item and a day and time to see what it would cost. Nothing is saved.</p>
      <div className="row">
        <label>Item<select required value={item} onChange={(e) => pickItem(e.target.value)}><option value="">Choose item…</option>{items.map((i) => <option key={i.id} value={i.id}>{i.name}</option>)}</select></label>
        {variants.length > 0 && <label>Size<select required value={variant} onChange={(e) => setVariant(e.target.value)}><option value="">Choose size…</option>{variants.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</select></label>}
        <label>Kind of order<select value={type} onChange={(e) => setType(e.target.value)}>{ORDER_TYPES.map((t) => <option key={t.code} value={t.code}>{t.label}</option>)}</select></label>
        {type === 'DINE_IN' && floor.length > 0 && <label>Table<select value={table} onChange={(e) => setTable(e.target.value)}><option value="">Any table</option>{floor.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}</select></label>}
        <label>Day and time<input type="datetime-local" required value={at} onChange={(e) => setAt(e.target.value)} /></label>
        <button className="btn primary" disabled={busy || !outlet || !item}>Check price</button>
      </div>
      {error && <div role="alert" className="alert">{error}</div>}
      {result && <p role="status" className="price-result">{result.ruleName
        ? <><strong>{result.itemName}</strong> would cost <strong>₹{result.price}</strong> because of “{result.ruleName}” (usual price ₹{result.listPrice}).</>
        : <><strong>{result.itemName}</strong> would cost <strong>₹{result.price}</strong>, the usual price. No rule applies then.</>}</p>}
    </form>
  )
}

/** S19 Price rules: a different price for part of the day, some days or one kind of order (happy hour, lunch menu, delivery-only prices). */
export default function PriceRulesPage() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [rules, setRules] = useState<Rule[] | null>(null)
  const [areas, setAreas] = useState<Named[]>([]); const [floor, setFloor] = useState<Floor[]>([])
  const [cats, setCats] = useState<Named[]>([]); const [items, setItems] = useState<Item[]>([]); const [variants, setVariants] = useState<Variant[]>([])
  const [draft, setDraft] = useState<Draft>(blank()); const [editing, setEditing] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)

  const load = useCallback(async (o: string) => { try { setRules(await api<Rule[]>('/price-rules?outletId=' + o)) } catch (e) { setError(msg(e)) } }, [])
  useEffect(() => {
    api<{ id: string }[]>('/outlets').then(async (l) => {
      const o = l[0]?.id; if (!o) return
      setOutlet(o)
      const [c, i, a, f] = await Promise.all([api<Named[]>('/menu/categories?outletId=' + o), api<Item[]>('/menu/items?outletId=' + o), api<Named[]>('/floor/areas?outletId=' + o), api<Floor[]>('/floor/tables?outletId=' + o)]); setCats(c); setItems(i); setAreas(a); setFloor(f)
      await load(o)
    }).catch((e) => setError(msg(e)))
  }, [load])
  const pickedItem = draft.scope === 'VARIANT' ? draft.itemId : ''
  useEffect(() => {
    if (!pickedItem) { setVariants([]); return }
    api<Variant[]>(`/menu/items/${pickedItem}/variants`).then(setVariants).catch(() => setVariants([]))
  }, [pickedItem])

  const set = (p: Partial<Draft>) => setDraft((d) => ({ ...d, ...p }))
  const limited = draft.areas.length > 0 || draft.tables.length > 0
  /** Choosing tables or areas turns the kind of order to dine-in, since a table only exists on a dine-in order. */
  const pickWhere = (p: Partial<Draft>) => setDraft((d) => { const n = { ...d, ...p }; return n.areas.length + n.tables.length > 0 ? { ...n, types: ['DINE_IN'] } : n })
  const toggle = <T,>(list: T[], v: T) => (list.includes(v) ? list.filter((x) => x !== v) : [...list, v])
  async function run(fn: () => Promise<unknown>, done: string) {
    if (!outlet) return false
    setBusy(true); setError(null); setOk(null)
    try { await fn(); setOk(done); await load(outlet); return true } catch (e) { setError(msg(e)); return false } finally { setBusy(false) }
  }
  async function save(e: FormEvent) {
    e.preventDefault()
    if (draft.days.length === 0) { setError('Choose at least one day.'); return }
    if (draft.types.length === 0) { setError('Choose at least one kind of order.'); return }
    let clash: Overlap[] = []
    const saved = await run(async () => {
      const r = await (editing
        ? api<Rule>('/price-rules/' + editing, { method: 'PUT', body: JSON.stringify(toBody(draft)) })
        : api<Rule>('/price-rules?outletId=' + outlet, { method: 'POST', body: JSON.stringify(toBody(draft)) }))
      clash = r?.overlaps ?? []
    }, editing ? 'Rule changed. Orders already open keep the price they were given.' : 'Rule added.')
    if (saved) {
      setDraft(blank()); setEditing(null)
      if (clash.length > 0) setOk((o) => `${o ?? ''} Note: ${clash.map(overlapText).join(' ')}`.trim())
    }
  }
  function edit(r: Rule) { setEditing(r.id); setOk(null); setError(null); setDraft(draftOf(r)) }
  const body = (r: Rule, active: boolean) => JSON.stringify(toBody({ ...draftOf(r), active }))
  const switchRule = (r: Rule) => run(() => api('/price-rules/' + r.id, { method: 'PUT', body: body(r, !r.active) }), r.active ? 'Rule switched off.' : 'Rule switched on.')
  const remove = (r: Rule) => { if (window.confirm(`Delete the rule "${r.name}"? Orders already open keep their price.`)) void run(() => api('/price-rules/' + r.id, { method: 'DELETE' }), 'Rule deleted.') }

  return (
    <div className="workspace-page price-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">🏷️</span>
        <div><p className="workspace-eyebrow">HAPPY HOUR · LUNCH PRICES · DELIVERY PRICES</p><h2>Price rules</h2><p>Charge a different price at certain times. The rule running when an item is added sets its price.</p></div></header>
      {error && <div role="alert" className="alert">{error}</div>}
      {ok && <p role="status">{ok}</p>}
      <section className="panel stack" aria-label="Price rules list">
        <h3>Your rules</h3>
        {!rules && !error && <p role="status">Loading…</p>}
        {rules && rules.length === 0 && <p className="muted">No rules yet. Add one below, for example a happy-hour price for tea from 17:00 to 19:00.</p>}
        {rules && rules.length > 0 && <ul className="price-list">{rules.map((r) => (
          <li key={r.id} className={'price-rule' + (r.activeNow ? ' now' : '')}>
            <div className="price-rule-top"><strong>{r.name}</strong>
              <span className={'price-chip ' + (!r.active ? 'off' : r.activeNow ? 'now' : 'wait')}>{!r.active ? 'Switched off' : r.activeNow ? 'Running now' : 'Not running now'}</span></div>
            <p>{r.targetName} <span className="muted">({r.scopeType === 'CATEGORY' ? 'whole category' : r.scopeType === 'VARIANT' ? 'one size' : 'item'})</span> → <strong>{effect(r)}</strong></p>
            <div className="price-week" role="img" aria-label={'Days: ' + DAYS.filter((d) => r.weekdays.includes(d.n)).map((d) => d.label).join(', ')}>
              {DAYS.map((d) => <span key={d.n} className={r.weekdays.includes(d.n) ? 'on' : ''}>{d.label}</span>)}</div>
            {((r.tableIds?.length ?? 0) > 0 || (r.areaIds?.length ?? 0) > 0) && <p className="muted">Only for {[...(r.areaIds ?? []).map((id) => 'area ' + (areas.find((a) => a.id === id)?.name ?? 'removed')), ...(r.tableIds ?? []).map((id) => 'table ' + (floor.find((f) => f.id === id)?.name ?? 'removed'))].join(', ')}</p>}
            <p className="muted">{r.startTime}–{r.endTime} · {r.orderTypes.map(orderTypeLabel).join(', ')}{r.validFrom || r.validTo ? ` · ${r.validFrom ?? 'any day'} to ${r.validTo ?? 'any day'}` : ''}{r.priority ? ` · priority ${r.priority}` : ''}</p>
            {(r.overlaps ?? []).map((o) => <p key={o.name} className="price-overlap" role="note">{overlapText(o)}</p>)}
            <div className="row"><button className="btn" disabled={busy} onClick={() => edit(r)}>Edit</button><button className="btn" disabled={busy} onClick={() => void switchRule(r)}>{r.active ? 'Switch off' : 'Switch on'}</button><button className="btn" disabled={busy} onClick={() => remove(r)}>Delete</button></div>
          </li>))}</ul>}
      </section>

      <Tester outlet={outlet} items={items} floor={floor} />

      <form className="panel stack price-form" onSubmit={(e) => void save(e)} aria-label={editing ? 'Change price rule' : 'Add price rule'}>
        <h3>{editing ? 'Change rule' : 'Add a rule'}</h3>
        <label>Rule name<input required maxLength={80} value={draft.name} onChange={(e) => set({ name: e.target.value })} placeholder="e.g. Happy hour" /></label>
        <label>Applies to<select value={draft.scope} onChange={(e) => set({ scope: e.target.value as Scope, itemId: '', variantId: '', categoryId: '', ...(e.target.value === 'CATEGORY' && draft.action === 'PRICE_OVERRIDE' ? { action: 'PERCENT_OFF' as const } : {}) })}>
          <option value="ITEM">One item</option><option value="VARIANT">One size of an item</option><option value="CATEGORY">A whole category</option></select></label>
        {(draft.scope === 'ITEM' || draft.scope === 'VARIANT') && <label>Item<select required value={draft.itemId} onChange={(e) => set({ itemId: e.target.value, variantId: '' })}><option value="">Choose item…</option>{items.map((i) => <option key={i.id} value={i.id}>{i.name}</option>)}</select></label>}
        {draft.scope === 'VARIANT' && <label>Size<select required value={draft.variantId} onChange={(e) => set({ variantId: e.target.value })}><option value="">Choose size…</option>{variants.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</select></label>}
        {draft.scope === 'CATEGORY' && <label>Category<select required value={draft.categoryId} onChange={(e) => set({ categoryId: e.target.value })}><option value="">Choose category…</option>{cats.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}</select></label>}
        <div className="row">
          <label>What it does<select value={draft.action} onChange={(e) => set({ action: e.target.value as Draft['action'] })}>{draft.scope !== 'CATEGORY' && <option value="PRICE_OVERRIDE">Fixed price</option>}<option value="PERCENT_OFF">Percent off</option><option value="PERCENT_MORE">Percent extra</option></select></label>
          <label>{draft.action === 'PRICE_OVERRIDE' ? 'Price (₹)' : draft.action === 'PERCENT_MORE' ? 'Percent extra' : 'Percent off'}<input required inputMode="decimal" value={draft.value} onChange={(e) => set({ value: e.target.value })} placeholder={draft.action === 'PRICE_OVERRIDE' ? 'e.g. 80' : 'e.g. 10'} /></label>
        </div>
        <fieldset><legend>Days</legend><div className="price-checks">{DAYS.map((d) => <label key={d.n}><input type="checkbox" checked={draft.days.includes(d.n)} onChange={() => set({ days: toggle(draft.days, d.n) })} />{d.label}</label>)}</div></fieldset>
        <div className="row"><label>From<input type="time" required value={draft.start} onChange={(e) => set({ start: e.target.value })} /></label><label>Until<input type="time" required value={draft.end} onChange={(e) => set({ end: e.target.value })} /></label></div>
        <p className="muted">An end time earlier than the start time carries past midnight, for example 22:00 to 02:00.</p>
        {(areas.length > 0 || floor.length > 0) && <fieldset><legend>Tables (optional)</legend>
          <p className="muted">Leave all unticked for every table. Ticking an area or a table makes the rule apply to dine-in orders there only.</p>
          {areas.length > 0 && <div className="price-checks" aria-label="Areas">{areas.map((a) => <label key={a.id}><input type="checkbox" checked={draft.areas.includes(a.id)} onChange={() => pickWhere({ areas: toggle(draft.areas, a.id) })} />Area {a.name}</label>)}</div>}
          {floor.length > 0 && <div className="price-checks" aria-label="Tables">{floor.map((f) => <label key={f.id}><input type="checkbox" checked={draft.tables.includes(f.id)} onChange={() => pickWhere({ tables: toggle(draft.tables, f.id) })} />Table {f.name}</label>)}</div>}</fieldset>}
        <fieldset><legend>Kind of order</legend><div className="price-checks">{ORDER_TYPES.map((t) => <label key={t.code}><input type="checkbox" disabled={limited} checked={draft.types.includes(t.code)} onChange={() => set({ types: toggle(draft.types, t.code) })} />{t.label}</label>)}</div>{limited && <p className="muted">A rule for certain tables is for dine-in orders only.</p>}</fieldset>
        <div className="row"><label>First day (optional)<input type="date" value={draft.from} onChange={(e) => set({ from: e.target.value })} /></label><label>Last day (optional)<input type="date" value={draft.to} onChange={(e) => set({ to: e.target.value })} /></label>
          <label>Priority<input type="number" min={0} max={1000} value={draft.priority} onChange={(e) => set({ priority: e.target.value })} /></label></div>
        <p className="muted">If two rules cover the same item, the higher priority wins; after that the more specific rule, then the lower price.</p>
        <label className="price-active"><input type="checkbox" checked={draft.active} onChange={(e) => set({ active: e.target.checked })} />Rule is on</label>
        <div className="row"><button className="btn primary" disabled={busy || !outlet}>{editing ? 'Save changes' : 'Add rule'}</button>{editing && <button type="button" className="btn" onClick={() => { setEditing(null); setDraft(blank()) }}>Cancel</button>}</div>
      </form>
    </div>
  )
}
