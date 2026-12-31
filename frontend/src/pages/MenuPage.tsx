import { useCallback, useEffect, useMemo, useState } from 'react'
import { shrinkToJpeg } from '../lib/resizeImage'
import { api, assetUrl, ApiError, type Session } from '../lib/api'
import StarterMenuCard from './StarterMenuCard'
import FoodImage from '../components/FoodImage'
import Pagination from '../components/Pagination'
import { foodIcon } from '../lib/foodIcon'
type Outlet = { id: string; name: string }
type Category = { id: string; name: string; active: boolean; sortOrder: number }
type Item = { id: string; categoryId: string; name: string; basePrice: string; foodType: string; available: boolean; hsnSacCode?: string | null; version: number }
const errText = (err: unknown, fallback: string) => (err instanceof ApiError ? (err.details[0]?.message ?? err.message) : fallback)
type State = { kind: 'loading' } | { kind: 'error'; message: string } | { kind: 'ready'; outlet: Outlet; cats: Category[]; items: Item[] }

export default function MenuPage({ session }: { session: Session }) {
  const [st, setSt] = useState<State>({ kind: 'loading' })
  const [msg, setMsg] = useState<string | null>(null)
  const [q, setQ] = useState(''); const [editing, setEditing] = useState<string | null>(null)
  const [dragId, setDragId] = useState<string | null>(null)
  const [selectedCategory, setSelectedCategory] = useState('all')
  const [viewMode, setViewMode] = useState<'grid' | 'list'>('grid')
  const [page, setPage] = useState(1)
  const [pics, setPics] = useState<Record<string, string>>({}); const [picBusy, setPicBusy] = useState<string | null>(null)
  const canEdit = session.user.role === 'OWNER' || session.user.role === 'MANAGER'
  const pageSize = 9
  const load = useCallback(async () => {
    setSt({ kind: 'loading' })
    try {
      const outlets = await api<Outlet[]>('/outlets')
      if (!outlets.length) throw new ApiError(404, 'NO_OUTLET', 'No outlet found for this restaurant.')
      const o = outlets[0]
      const [cats, items] = await Promise.all([api<Category[]>(`/menu/categories?outletId=${o.id}`), api<Item[]>(`/menu/items?outletId=${o.id}`)])
      const refs = await api<{ itemId: string; version: number }[]>(`/menu/photos?outletId=${o.id}`).catch(() => [])
      setPics(Object.fromEntries((Array.isArray(refs) ? refs : []).map((r) => [r.itemId, assetUrl(`/api/v1/public/menu-photos/${r.itemId}?v=${r.version}`)])))
      setSt({ kind: 'ready', outlet: o, cats: cats.filter((c) => c.active), items })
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
  /** Takes a dish off the menu. It is hidden, not erased, so old bills and reports keep showing it. */
  async function removeItem(item: Item) {
    if (!window.confirm(`Remove "${item.name}" from the menu? Old bills will still show it.`)) return
    if (await patchItem(item, { active: false })) setSt((cur) => (cur.kind === 'ready' ? { ...cur, items: cur.items.filter((x) => x.id !== item.id) } : cur))
  }
  async function removeCategory(c: Category) {
    if (st.kind !== 'ready') return
    if (!window.confirm(`Remove the category "${c.name}"?`)) return
    try {
      await api(`/menu/categories/${c.id}`, { method: 'PATCH', body: JSON.stringify({ active: false }) })
      if (selectedCategory === c.id) setSelectedCategory('all')
      setMsg(null); await load()
    } catch (err) { setMsg(errText(err, 'Could not remove the category.')) }
  }
  async function setPhoto(item: Item, file: File | undefined) {
    if (!file) return
    setPicBusy(item.id); setMsg(null)
    try {
      const jpg = await shrinkToJpeg(file)
      await api(`/menu/items/${item.id}/photo`, { method: 'PUT', headers: { 'Content-Type': 'image/jpeg' }, body: jpg })
      setPics((cur) => ({ ...cur, [item.id]: assetUrl(`/api/v1/public/menu-photos/${item.id}?v=${Date.now()}`) }))
    } catch (e) { setMsg(e instanceof ApiError ? e.message : 'Could not save that picture. Try another one.') } finally { setPicBusy(null) }
  }
  async function removePhoto(item: Item) {
    setPicBusy(item.id); setMsg(null)
    try { await api(`/menu/items/${item.id}/photo`, { method: 'DELETE' }); setPics((cur) => { const n = { ...cur }; delete n[item.id]; return n }) }
    catch (e) { setMsg(e instanceof ApiError ? e.message : 'Could not remove the picture.') } finally { setPicBusy(null) }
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
    await saveOrder(order)
  }
  async function saveOrder(order: Category[]) {
    if (st.kind !== 'ready') return
    try {
      const updated = await Promise.all(order.map((c, n) => (c.sortOrder === n ? Promise.resolve(c) : api<Category>(`/menu/categories/${c.id}`, { method: 'PATCH', body: JSON.stringify({ sortOrder: n }) }))))
      setSt({ ...st, cats: updated }); setMsg(null)
    } catch (err) { setMsg(errText(err, 'Could not reorder the categories.')); await load() }
  }
  /** Drag and drop: the dragged category takes the place of the one it is dropped on. */
  async function dropCategory(targetId: string) {
    const from = dragId; setDragId(null)
    if (st.kind !== 'ready' || !from || from === targetId) return
    const order = [...st.cats]; const a = order.findIndex((c) => c.id === from); const b = order.findIndex((c) => c.id === targetId)
    if (a < 0 || b < 0) return
    order.splice(b, 0, order.splice(a, 1)[0])
    await saveOrder(order)
  }
  const needle = q.trim().toLowerCase()
  const filteredItems = useMemo(() => st.kind !== 'ready' ? [] : st.items.filter((item) =>
    (selectedCategory === 'all' || item.categoryId === selectedCategory) &&
    (!needle || item.name.toLowerCase().includes(needle))), [st, selectedCategory, needle])
  const pageCount = Math.max(1, Math.ceil(filteredItems.length / pageSize))
  const currentPage = Math.min(page, pageCount)
  const pageItems = filteredItems.slice((currentPage - 1) * pageSize, currentPage * pageSize)
  const activeCategory = st.kind === 'ready' ? st.cats.find((category) => category.id === selectedCategory) : undefined

  return (
    <div className="manager-menu">
      {msg && <div role="alert" className="alert">{msg}</div>}
      {st.kind === 'loading' && <p role="status">Loading menu…</p>}
      {st.kind === 'error' && <div role="alert" className="alert">{st.message} <button className="btn" onClick={() => void load()}>Retry</button></div>}
      {st.kind === 'ready' && (<>
        <header className="manager-menu-heading">
          <div className="manager-menu-title"><span className="manager-menu-mark" aria-hidden="true">🍽️</span><div><p className="workspace-eyebrow">MENU MANAGEMENT</p><h2>Menu</h2><p>Manage your restaurant menu easily</p></div></div>
          <label className="manager-menu-search"><span className="sr-only">Search menu items</span><svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><circle cx="11" cy="11" r="7" /><path d="m16 16 4 4" /></svg><input type="search" aria-label="Search items" value={q} onChange={(e) => { setQ(e.target.value); setPage(1) }} placeholder="Search item..." /></label>
          <div className="p2-view-switch" role="group" aria-label="Menu layout">
            <button className={viewMode === 'grid' ? 'on' : ''} aria-pressed={viewMode === 'grid'} onClick={() => setViewMode('grid')}>▦ Grid</button>
            <button className={viewMode === 'list' ? 'on' : ''} aria-pressed={viewMode === 'list'} onClick={() => setViewMode('list')}>☷ List</button>
          </div>
        </header>
        <div className="manager-menu-content">
          <div className="manager-menu-workspace">
            <section className="manager-menu-hero" aria-label="Delicious menu, serve happiness">
              <img src="/foods/hero-reference.jpg" alt="Delicious Menu — Serve Happiness" />
            </section>
            {st.cats.length === 0 ? <p className="panel">No menu yet.{canEdit ? ' Add your first category from Quick Actions.' : ' Ask your manager to add items.'}</p> : (
              <div className="manager-menu-layout">
            <aside className="manager-menu-sidebar" aria-label="Categories">
              <h3><span aria-hidden="true">▦</span> Categories</h3>
              <button className={selectedCategory === 'all' ? 'manager-category on' : 'manager-category'} aria-pressed={selectedCategory === 'all'} onClick={() => { setSelectedCategory('all'); setPage(1) }}><span aria-hidden="true">🍽️</span> All items <small>{st.items.length}</small></button>
              {st.cats.map((category, index) => (
                <div className={'manager-category-row' + (dragId === category.id ? ' dragging' : '')} key={category.id} draggable={canEdit} title={canEdit ? 'Drag to change the order' : undefined}
                  onDragStart={(e) => { if (!canEdit) return; setDragId(category.id); e.dataTransfer.effectAllowed = 'move'; e.dataTransfer.setData('text/plain', category.id) }}
                  onDragOver={(e) => { if (dragId) e.preventDefault() }} onDrop={(e) => { e.preventDefault(); void dropCategory(category.id) }} onDragEnd={() => setDragId(null)}>
                  <button className={selectedCategory === category.id ? 'manager-category on' : 'manager-category'} aria-pressed={selectedCategory === category.id} onClick={() => { setSelectedCategory(category.id); setPage(1) }}>
                    <span aria-hidden="true">{foodIcon(category.name)}</span><span>{category.name}</span><small>{st.items.filter((item) => item.categoryId === category.id).length}</small>
                  </button>
                  {canEdit && <span className="manager-category-move">
                    <button className="btn small" aria-label={`Remove category ${category.name}`} title={st.items.some((item) => item.categoryId === category.id) ? 'Remove the dishes in it first' : 'Remove this category'} disabled={st.items.some((item) => item.categoryId === category.id)} onClick={() => void removeCategory(category)}>✕</button>
                    <button className="btn small" aria-label={`Move ${category.name} up`} disabled={index === 0} onClick={() => void move(index, -1)}>↑</button>
                    <button className="btn small" aria-label={`Move ${category.name} down`} disabled={index === st.cats.length - 1} onClick={() => void move(index, 1)}>↓</button>
                  </span>}
                </div>
              ))}
            </aside>
            <section className="manager-menu-center" aria-label="Menu items">
              <div className="manager-menu-section-heading"><div><span aria-hidden="true">−</span><h3>{activeCategory?.name ?? 'All items'}</h3></div><span className="manager-menu-count">{filteredItems.length} item{filteredItems.length === 1 ? '' : 's'}</span></div>
              {filteredItems.length === 0 ? <p className="muted panel">{needle ? 'No items match this search.' : 'No items in this category.'}</p> : (
                <div className={`manager-menu-grid ${viewMode}`}>
                  {pageItems.map((item) => {
                    const category = st.cats.find((entry) => entry.id === item.categoryId)
                    return <article key={item.id} className="manager-menu-card">
                      {editing === item.id ? (
                        <form className="manager-menu-edit" onSubmit={(e) => void saveItem(e, item)} aria-label={`Edit ${item.name}`}>
                          <input name="name" aria-label="Edit name" defaultValue={item.name} required maxLength={120} />
                          <input name="basePrice" aria-label="Edit amount" defaultValue={item.basePrice} inputMode="decimal" pattern="\d{1,10}(\.\d{1,2})?" required />
                          <input name="hsnSacCode" aria-label="Edit HSN or SAC code" defaultValue={item.hsnSacCode ?? ''} placeholder="HSN/SAC" inputMode="numeric" pattern="\d{2,8}" maxLength={8} />
                          <button className="btn primary">Save</button><button type="button" className="btn" onClick={() => setEditing(null)}>Cancel</button>
                        </form>
                      ) : <>
                        <div className="manager-menu-card-photo"><FoodImage name={item.name} category={category?.name} foodType={item.foodType} photo={pics[item.id]} className="manager-item-photo" /></div>
                        <div className="manager-menu-card-info"><strong>{item.name}</strong><span>₹{item.basePrice}</span>{!item.available && <em className="muted"> (unavailable)</em>}</div>
                        <div className="manager-menu-card-actions">
                          {canEdit && <label className="check"><input type="checkbox" aria-label={`Available: ${item.name}`} checked={item.available} onChange={(e) => void patchItem(item, { available: e.target.checked })} /> Available</label>}
                          {canEdit && <button className="btn small" aria-label={`Edit ${item.name}`} onClick={() => setEditing(item.id)}>Edit</button>}
                          {canEdit && <button className="btn small" aria-label={`Remove ${item.name}`} onClick={() => void removeItem(item)}>Remove</button>}
                          {canEdit && <label className="btn small" aria-label={`${pics[item.id] ? 'Change' : 'Add'} picture of ${item.name}`}>{picBusy === item.id ? 'Saving…' : pics[item.id] ? 'Change picture' : 'Add picture'}<input type="file" accept="image/*" hidden disabled={picBusy === item.id} onChange={(e) => { void setPhoto(item, e.target.files?.[0]); e.target.value = '' }} /></label>}
                          {canEdit && pics[item.id] && <button className="btn small" aria-label={`Remove picture of ${item.name}`} disabled={picBusy === item.id} onClick={() => void removePhoto(item)}>Remove picture</button>}
                        </div>
                      </>}
                    </article>
                  })}
                </div>
              )}
              <Pagination page={currentPage} pageSize={pageSize} totalItems={filteredItems.length} label="Menu items" onPageChange={setPage} />
            </section>
              </div>
            )}
          </div>
          <aside className="manager-menu-quick" aria-label="Quick actions">
            <h3><span aria-hidden="true">🛒</span> Quick Actions</h3>
            {canEdit && <StarterMenuCard outletId={st.outlet.id} hasItems={st.items.length > 0} onApplied={() => void load()} />}
            {canEdit && <form className="manager-quick-form" onSubmit={addCategory}>
              <h4>Add category</h4><input name="name" placeholder="Category name" aria-label="Category name" required maxLength={80} /><button className="btn primary">Add category</button>
            </form>}
            {canEdit && st.cats.length > 0 && <form className="manager-quick-form" onSubmit={addItem}>
              <h4>Add menu item</h4>
              <select name="categoryId" aria-label="Category" required>{st.cats.map((category) => <option key={category.id} value={category.id}>{category.name}</option>)}</select>
              <input name="name" placeholder="Item name" aria-label="Item name" required maxLength={120} />
              <input name="basePrice" placeholder="Price" aria-label="Price" inputMode="decimal" pattern="\d{1,10}(\.\d{1,2})?" required />
              <input name="hsnSacCode" placeholder="HSN/SAC (optional)" aria-label="HSN or SAC code" inputMode="numeric" pattern="\d{2,8}" maxLength={8} />
              <button className="btn primary">Add item</button>
            </form>}
          </aside>
        </div>
      </>)}
    </div>)
}
