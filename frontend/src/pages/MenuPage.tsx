import { useCallback, useEffect, useState } from 'react'
import { foodIcon } from '../lib/foodIcon'
import { api, ApiError, type Session } from '../lib/api'
import StarterMenuCard from './StarterMenuCard'
type Outlet = { id: string; name: string }
type Category = { id: string; name: string; active: boolean; sortOrder: number }
type Item = { id: string; categoryId: string; name: string; basePrice: string; foodType: string; available: boolean; hsnSacCode?: string | null; version: number }
const errText = (err: unknown, fallback: string) => (err instanceof ApiError ? (err.details[0]?.message ?? err.message) : fallback)
type State = { kind: 'loading' } | { kind: 'error'; message: string } | { kind: 'ready'; outlet: Outlet; cats: Category[]; items: Item[] }

export default function MenuPage({ session }: { session: Session }) {
  const [st, setSt] = useState<State>({ kind: 'loading' })
  const [msg, setMsg] = useState<string | null>(null)
  const [q, setQ] = useState(''); const [editing, setEditing] = useState<string | null>(null)
  const canEdit = session.user.role === 'OWNER' || session.user.role === 'MANAGER'
  const load = useCallback(async () => {
    setSt({ kind: 'loading' })
    try {
      const outlets = await api<Outlet[]>('/outlets')
      if (!outlets.length) throw new ApiError(404, 'NO_OUTLET', 'No outlet found for this restaurant.')
      const o = outlets[0]
      const [cats, items] = await Promise.all([api<Category[]>(`/menu/categories?outletId=${o.id}`), api<Item[]>(`/menu/items?outletId=${o.id}`)])
      setSt({ kind: 'ready', outlet: o, cats, items })
    } catch (e) { setSt({ kind: 'error', message: e instanceof ApiError ? e.message : 'Something went wrong.' }) }
  }, [])
  useEffect(() => { void load() }, [load])

  async function addCategory(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (st.kind !== 'ready') return
    const form = e.currentTarget; const name = String(new FormData(form).get('name') ?? '').trim(); if (!name) return
    try { await api('/menu/categories', { method: 'POST', body: JSON.stringify({ outletId: st.outlet.id, name }) }); form.reset(); setMsg(null); await load() }
    catch (err) { setMsg(err instanceof ApiError ? err.message : 'Could not add the category.') }
  }
  async function addItem(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (st.kind !== 'ready') return
    const form = e.currentTarget; const f = new FormData(form)
    try {
      await api('/menu/items', { method: 'POST', body: JSON.stringify({ outletId: st.outlet.id, categoryId: f.get('categoryId'), name: f.get('name'), basePrice: f.get('basePrice'), hsnSacCode: String(f.get('hsnSacCode') ?? '').trim() || undefined }) })
      form.reset(); setMsg(null); await load()
    } catch (err) { setMsg(err instanceof ApiError ? (err.details[0]?.message ?? err.message) : 'Could not add the item.') }
  }

  const patchItem = async (i: Item, body: Record<string, unknown>) => {
    try {
      const u = await api<Item>(`/menu/items/${i.id}`, { method: 'PATCH', body: JSON.stringify({ ...body, version: i.version }) })
      setSt((cur) => (cur.kind === 'ready' ? { ...cur, items: cur.items.map((x) => (x.id === u.id ? u : x)) } : cur)); setMsg(null); return true
    } catch (err) { setMsg(errText(err, 'Could not save the item.')); return false }
  }
  async function saveItem(e: React.FormEvent<HTMLFormElement>, i: Item) {
    e.preventDefault(); const f = new FormData(e.currentTarget)
    if (await patchItem(i, { name: String(f.get('name') ?? '').trim(), basePrice: String(f.get('basePrice') ?? '').trim(), hsnSacCode: String(f.get('hsnSacCode') ?? '').trim() })) setEditing(null)
  }
  /** Gives the categories explicit positions 0..n-1 (swapping two with equal numbers would change nothing), then moves one step. */
  async function move(index: number, dir: -1 | 1) {
    if (st.kind !== 'ready') return
    const order = [...st.cats]; const j = index + dir; if (j < 0 || j >= order.length) return
    ;[order[index], order[j]] = [order[j], order[index]]
    try {
      const updated = await Promise.all(order.map((c, n) => (c.sortOrder === n ? Promise.resolve(c) : api<Category>(`/menu/categories/${c.id}`, { method: 'PATCH', body: JSON.stringify({ sortOrder: n }) }))))
      setSt({ ...st, cats: updated }); setMsg(null)
    } catch (err) { setMsg(errText(err, 'Could not reorder the categories.')); await load() }
  }
  const needle = q.trim().toLowerCase()

  return (
    <div className="stack">
      <h2>Menu</h2>
      {msg && <div role="alert" className="alert">{msg}</div>}
      {st.kind === 'loading' && <p role="status">Loading menu…</p>}
      {st.kind === 'error' && <div role="alert" className="alert">{st.message} <button className="btn" onClick={() => void load()}>Retry</button></div>}
      {st.kind === 'ready' && (<>
        {canEdit && <StarterMenuCard outletId={st.outlet.id} hasItems={st.items.length > 0} onApplied={() => void load()} />}
        {canEdit && (<div className="row">
          <form onSubmit={addCategory} className="inline"><input name="name" placeholder="New category" aria-label="Category name" required maxLength={80} /><button className="btn">Add category</button></form>
          {st.cats.length > 0 && (<form onSubmit={addItem} className="inline">
            <select name="categoryId" aria-label="Category" required>{st.cats.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}</select>
            <input name="name" placeholder="Item name" aria-label="Item name" required maxLength={120} />
            <input name="basePrice" placeholder="Price" aria-label="Price" inputMode="decimal" pattern="\d{1,10}(\.\d{1,2})?" required />
            <input name="hsnSacCode" placeholder="HSN/SAC (optional)" aria-label="HSN or SAC code" inputMode="numeric" pattern="\d{2,8}" maxLength={8} />
            <button className="btn primary">Add item</button></form>)}
        </div>)}
        {st.cats.length > 0 && <label>Search items<input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="name" /></label>}
        {st.cats.length === 0 ? <p className="panel">No menu yet.{canEdit ? ' Add your first category above.' : ' Ask your manager to add items.'}</p>
          : st.cats.map((c, n) => { const mine = st.items.filter((i) => i.categoryId === c.id && (!needle || i.name.toLowerCase().includes(needle)))
            if (needle && mine.length === 0) return null
            return (
            <section key={c.id} className="panel"><div className="inline"><h3><span className="menu-icon" aria-hidden="true">{foodIcon(c.name)}</span>{c.name}</h3>
              {canEdit && !needle && <><button className="btn" aria-label={`Move ${c.name} up`} disabled={n === 0} onClick={() => void move(n, -1)}>↑</button>
                <button className="btn" aria-label={`Move ${c.name} down`} disabled={n === st.cats.length - 1} onClick={() => void move(n, 1)}>↓</button></>}</div>
              {mine.length === 0 ? <p className="muted">No items in this category.</p>
                : <ul className="items">{mine.map((i) => <li key={i.id}>{editing === i.id ? (
                  <form className="inline" onSubmit={(e) => void saveItem(e, i)} aria-label={`Edit ${i.name}`}>
                    <input name="name" aria-label="Edit name" defaultValue={i.name} required maxLength={120} />
                    <input name="basePrice" aria-label="Edit amount" defaultValue={i.basePrice} inputMode="decimal" pattern="\d{1,10}(\.\d{1,2})?" required />
                    <input name="hsnSacCode" aria-label="Edit HSN or SAC code" defaultValue={i.hsnSacCode ?? ''} placeholder="HSN/SAC" inputMode="numeric" pattern="\d{2,8}" maxLength={8} />
                    <button className="btn primary">Save</button><button type="button" className="btn" onClick={() => setEditing(null)}>Cancel</button></form>)
                  : (<><span><span className="menu-icon" aria-hidden="true">{foodIcon(i.name, i.foodType)}</span>{i.name}{!i.available && <em className="muted"> (unavailable)</em>}</span><span>₹{i.basePrice}</span>
                    {canEdit && <><label className="check"><input type="checkbox" aria-label={`Available: ${i.name}`} checked={i.available} onChange={(e) => void patchItem(i, { available: e.target.checked })} /> Available</label>
                      <button className="btn" aria-label={`Edit ${i.name}`} onClick={() => setEditing(i.id)}>Edit</button></>}</>)}</li>)}</ul>}
            </section>) })}
      </>)}
    </div>)
}
