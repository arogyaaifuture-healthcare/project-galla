import { useCallback, useEffect, useMemo, useRef, useState, type KeyboardEvent as ReactKeyboardEvent } from 'react'
import { foodIcon } from '../../lib/foodIcon'
import { api, ApiError, newIdempotencyKey } from '../../lib/api'
import { rupees } from '../../lib/format'
import { playActionSound } from '../../lib/actionSounds'
import { openDisplayWindow, publishDisplay } from '../../lib/display/channel'
import { createScanDetector, scanBeep } from '../../lib/scan/barcodeScan'
import FoodImage from '../../components/FoodImage'
import Pagination from '../../components/Pagination'
import DeliveryBar from '../delivery/DeliveryBar'
import BillPanel from './BillPanel'
import ItemPicker from './ItemPicker'
import OverrideDialog from './OverrideDialog'
import OpenItemDialog from './OpenItemDialog'
import { ArrowIcon, CardIcon, CartIcon, ChevronIcon, ClocheIcon, CrownIcon, GridIcon, ListIcon, PlusIcon, SearchIcon, StarIcon, TrashIcon } from './p2'
import type { OrderDetail, PosCatalog, PosItem, Table } from './types'
import { runningRuleFor } from './priceRules'
import { effect } from '../pricing/model'
import './pos2.css'
import { orderLabel } from './orderLabel'
import { NEEDS_INTERNET_HINT, useNoInternet } from '../../lib/offline/useNoInternet'

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const dot = (t: string) => <span className={'dot ' + t.toLowerCase()} aria-label={t === 'VEG' ? 'Veg' : t === 'NON_VEG' ? 'Non-veg' : t === 'EGG' ? 'Egg' : ''} />
const categoryIcon = (name: string) => {
  const key = name.toLowerCase()
  if (/\b(south indian|dosa)\b/.test(key)) return '🥞'
  if (/\b(dhaba|indian|curry)\b/.test(key)) return '🍛'
  if (/\bpizza\b/.test(key)) return '🍕'
  if (/\b(burger|sandwich)\b/.test(key)) return '🍔'
  if (/\b(chinese|noodle)\b/.test(key)) return '🥡'
  if (/\b(beverages?|drinks?)\b/.test(key)) return '☕'
  if (/\b(desserts?|sweets?)\b/.test(key)) return '🍰'
  if (/\bsnacks?\b/.test(key)) return '🥟'
  if (/\bsalads?\b/.test(key)) return '🥗'
  if (/\b(main course|mains?)\b/.test(key)) return '🍛'
  if (/\bbreads?\b/.test(key)) return '🫓'
  if (/\bsoups?\b/.test(key)) return '🍜'
  return foodIcon(name)
}
const categoryPhoto = (name: string) => {
  const key = name.toLowerCase()
  if (/\b(south indian|dosa)\b/.test(key)) return '/foods/category-south-indian.jpg'
  if (/\b(dhaba|indian|curry)\b/.test(key)) return '/foods/category-indian.jpg'
  if (/\bpizza\b/.test(key)) return '/foods/category-pizza.jpg'
  if (/\b(burger|sandwich)\b/.test(key)) return '/foods/category-burger.jpg'
  if (/\b(chinese|noodle)\b/.test(key)) return '/foods/category-chinese.jpg'
  if (/\b(beverages?|drinks?)\b/.test(key)) return '/foods/category-beverages.jpg'
  if (/\b(desserts?|sweets?)\b/.test(key)) return '/foods/category-dessert.jpg'
  return null
}
type Filter = 'popular' | 'veg' | 'nonveg' | 'egg' | 'az'
const READY = 'Ready — pick up'
const MENU_PAGE_SIZE = 9
/** Grid view shows fewer, larger cards so each dish is easy to read and tap. */
const GRID_PAGE_SIZE = 6

/** S2 order screen: categories on the left, the menu in the middle, "Your Order" on the right. Draft lines are editable; sent lines are locked (cancel needs a reason, and a manager PIN for non-managers). */
export default function OrderScreen({ orderId, outletId, restaurant, outletInfo, role, tables, onBack }: { orderId: string; outletId: string; restaurant: string; outletInfo?: import('./BillSheet').BillOutlet; role: string; tables: Table[]; onBack: () => void }) {
  const [order, setOrder] = useState<OrderDetail | null>(null)
  const [cat, setCat] = useState<PosCatalog | null>(null)
  const [dragCat, setDragCat] = useState<string | null>(null)
  const canReorder = role === 'OWNER' || role === 'MANAGER'
  /** Drag a category onto another to put it there. The order is saved for the whole menu, so every counter sees it. */
  const dropCategory = async (targetId: string) => {
    const from = dragCat; setDragCat(null)
    if (!cat || !from || from === targetId) return
    const order = [...cat.categories]; const a = order.findIndex((c) => c.id === from); const b = order.findIndex((c) => c.id === targetId)
    if (a < 0 || b < 0) return
    order.splice(b, 0, order.splice(a, 1)[0])
    setCat({ ...cat, categories: order })
    try { await Promise.all(order.map((c, n) => api('/menu/categories/' + c.id, { method: 'PATCH', body: JSON.stringify({ sortOrder: n }) }))) }
    catch (e) { setError(msg(e)); setCat(cat) }
  }
  const [category, setCategory] = useState<string>('all'); const [q, setQ] = useState(''); const [filter, setFilter] = useState<Filter>('popular')
  const [viewMode, setViewMode] = useState<'grid' | 'list'>('grid')
  const [menuPage, setMenuPage] = useState(1)
  const [more, setMore] = useState(false); const [showReady, setShowReady] = useState(false); const [showOrder, setShowOrder] = useState(false)
  const menuGridRef = useRef<HTMLDivElement>(null)
  const [picking, setPicking] = useState<PosItem | null>(null)
  const [billing, setBilling] = useState(false); const [openItem, setOpenItem] = useState(false); const [saving, setSaving] = useState<string | null>(null); const [saveCat, setSaveCat] = useState(''); const [saved, setSaved] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const noNet = useNoInternet()
  const [pin, setPin] = useState<null | { reason: string; run: (token: string) => void }>(null)
  const canBill = ['OWNER', 'MANAGER', 'CASHIER'].includes(role)

  const load = useCallback(() => api<OrderDetail>('/orders/' + orderId).then(setOrder).catch((e) => setError(msg(e))), [orderId])
  useEffect(() => { load() }, [load])
  // After a takeaway/delivery is paid and the payment screen is closed, leave the finished order instead of showing it again.
  const [leaveWhenPaid, setLeaveWhenPaid] = useState(false)
  useEffect(() => { if (leaveWhenPaid && order && order.order.status === 'PAID' && order.order.orderType !== 'DINE_IN') onBack() }, [leaveWhenPaid, order, onBack])
  useEffect(() => { api<PosCatalog>('/catalog/pos?outletId=' + outletId).then(setCat).catch((e) => setError(msg(e))) }, [outletId])

  const mostOrdered = useMemo(() => { const top = [...(cat?.items ?? [])].sort((a, b) => (b.soldRecently ?? 0) - (a.soldRecently ?? 0))[0]; return top && (top.soldRecently ?? 0) > 0 ? top.id : null }, [cat])
  /** Categories outside their menu time right now (breakfast in the evening): shown dimmed, with their hours, and not orderable. The server refuses them too. */
  const later = useMemo(() => new Map((cat?.categories ?? []).filter((c) => c.servedNow === false).map((c) => [c.id, c.servedDuring ?? ''] as const)), [cat])
  const items = useMemo(() => {
    const s = q.trim().toLowerCase()
    const typeOf: Partial<Record<Filter, string>> = { veg: 'VEG', nonveg: 'NON_VEG', egg: 'EGG' }
    const list = (cat?.items ?? []).filter((i) => (category === 'all' ? !later.has(i.categoryId ?? '') : i.categoryId === category) && (!s || i.name.toLowerCase().includes(s) || (i.shortCode ?? '').toLowerCase() === s) && (!typeOf[filter] || i.foodType === typeOf[filter]))
    if (filter === 'popular') return [...list].sort((a, b) => (b.soldRecently ?? 0) - (a.soldRecently ?? 0))
    if (filter === 'az') return [...list].sort((a, b) => a.name.localeCompare(b.name))
    return list
  }, [cat, category, q, filter, later])
  const pageSize = viewMode === 'grid' ? GRID_PAGE_SIZE : MENU_PAGE_SIZE
  const pageCount = Math.max(1, Math.ceil(items.length / pageSize))
  const currentPage = Math.min(menuPage, pageCount)
  const visibleItems = items.slice((currentPage - 1) * pageSize, currentPage * pageSize)

  async function act<T>(fn: () => Promise<T>): Promise<T | undefined> {
    setBusy(true); setError(null)
    try { return await fn() } catch (e) { setError(msg(e)); return undefined } finally { setBusy(false) }
  }
  const post = (path: string, body: unknown, headers?: Record<string, string>) => api<OrderDetail>('/orders/' + orderId + path, { method: 'POST', body: JSON.stringify(body), headers })
  const addItem = (item: PosItem, v: { variantId?: string; modifierIds: string[]; quantity: string; notes?: string }) =>
    act(async () => { setOrder(await post('/items', { menuItemId: item.id, variantId: v.variantId, modifierIds: v.modifierIds, quantity: v.quantity, notes: v.notes })); setPicking(null) })
  const tap = (i: PosItem) => { if (!i.available || later.has(i.categoryId ?? '')) return; if (i.variants.length === 0 && i.groupIds.length === 0) void addItem(i, { modifierIds: [], quantity: '1' }); else setPicking(i) }
  useEffect(() => {
    if (!order) return
    const lines = order.items.filter((i) => i.status === 'ACTIVE' && i.comboRole !== 'COMPONENT').map((i) => ({ name: i.name, qty: i.quantity, amount: i.lineTotal }))
    const subtotal = lines.reduce((a, l) => a + Number(l.amount), 0).toFixed(2)
    const closed = order.order.status === 'PAID'
    publishDisplay({ type: 'cart', state: closed ? 'THANKS' : billing ? 'PAYING' : lines.length ? 'ORDERING' : 'IDLE', outletName: restaurant, lines, subtotal })
  }, [order, billing, restaurant])
  useEffect(() => () => publishDisplay({ type: 'cart', state: 'IDLE', outletName: restaurant, lines: [], subtotal: '0' }), [restaurant])
  const scanner = useRef(createScanDetector())
  const onSearchKey = (e: ReactKeyboardEvent<HTMLInputElement>) => {
    const code = scanner.current.key(e.key, e.timeStamp)
    if (!code) return
    e.preventDefault()
    const hit = cat?.items.find((i) => i.barcode === code)
    if (!hit) { setError('Barcode ' + code + ' not found'); return }
    setQ(''); setError(null); scanBeep(); tap(hit)
  }
  const send = () => act(async () => { const updated = await post('/kots', {}, { 'Idempotency-Key': newIdempotencyKey() }); setOrder(updated); playActionSound('kitchen') })
  const setQty = (id: string, quantity: string) => act(async () => setOrder(await api<OrderDetail>(`/orders/${orderId}/items/${id}`, { method: 'PATCH', body: JSON.stringify({ quantity }) })))
  const removeDraft = (id: string) => act(async () => setOrder(await api<OrderDetail>(`/orders/${orderId}/items/${id}`, { method: 'DELETE' })))
  const clearDrafts = (ids: string[]) => act(async () => { let last: OrderDetail | undefined; for (const id of ids) last = await api<OrderDetail>(`/orders/${orderId}/items/${id}`, { method: 'DELETE' }); if (last) setOrder(last) })
  const moveTo = (tableId: string) => act(async () => setOrder(await post('/transfer', { tableId })))

  async function cancelWith(path: string, reason: string, label: string, token?: string) {
    setBusy(true); setError(null)
    try { setOrder(await post(path, { reason }, token ? { 'X-Override-Token': token } : undefined)); if (path === '/cancel') onBack() }
    catch (e) {
      if (e instanceof ApiError && e.code === 'OVERRIDE_REQUIRED') setPin({ reason: label + ' A manager must approve it.', run: (t) => { setPin(null); void cancelWith(path, reason, label, t) } })
      else setError(msg(e))
    } finally { setBusy(false) }
  }
  const cancelLine = (id: string, name: string) => { const r = window.prompt(`Why is "${name}" being cancelled?`); if (r && r.trim()) void cancelWith(`/items/${id}/cancel`, r.trim(), `This item was already sent to the kitchen.`) }
  const cancelOrder = () => { const r = window.prompt('Why is this order being cancelled?'); if (r && r.trim()) void cancelWith('/cancel', r.trim(), 'The kitchen already has this order.') }

  if (!order) return <section className="panel">{error ? <div role="alert" className="alert">{error}</div> : <p role="status">Loading order…</p>}<button className="btn" onClick={onBack}>Back</button></section>
  const o = order.order; const active = order.items.filter((i) => i.status === 'ACTIVE'); const drafts = active.filter((i) => !i.kotId && i.comboRole !== 'COMPONENT'); const lines = active.filter((i) => i.comboRole !== 'COMPONENT')
  const partsOf = (id: string) => active.filter((p) => p.comboParentId === id); const linePrice = (i: (typeof lines)[number]) => (i.comboRole === 'HEADER' ? partsOf(i.id).reduce((sum, p) => sum + Number(p.lineTotal), 0).toFixed(2) : i.lineTotal)
  const closed = o.status === 'PAID' || o.status === 'CANCELLED'
  const free = tables.filter((t) => t.status === 'FREE' && t.active && t.id !== o.tableId)
  const ready = lines.filter((i) => i.kitchenStatus === 'READY')
  const label = o.tableName ? 'Table ' + o.tableName : o.orderType === 'TAKEAWAY' ? 'Takeaway' : 'Delivery'
  const activeCategoryName = cat?.categories.find((c) => c.id === category)?.name ?? 'All items'

  if (billing) return <BillPanel order={order} outletId={outletId} restaurant={restaurant} outletInfo={outletInfo} role={role} onClose={() => { setBilling(false); setLeaveWhenPaid(true); void load() }} onChanged={() => void load()} />

  const chip = (f: Filter, text: string, icon: string) => <button key={f} className={'p2-chip' + (filter === f ? ' on' : '')} aria-pressed={filter === f} onClick={() => { setFilter(f); setMenuPage(1) }}>{f === 'popular' ? <StarIcon /> : <span aria-hidden="true">{icon}</span>}{text}</button>

  /** Leaving a screen where nothing was ordered cancels the empty order, so opening "New takeaway" and coming back leaves no entry behind. */
  const leave = async () => {
    if (o.status === 'OPEN' && active.length === 0 && !busy && !noNet) { try { await post('/cancel', { reason: 'Nothing was ordered' }) } catch { /* it stays open; the cashier can cancel it by hand */ } }
    onBack()
  }
  return (
    <>
    <div className="pos2">
      <header className="p2-menu-toolbar">
        <div className="p2-toolbar-title"><span className="p2-menu-title-icon" aria-hidden="true"><ClocheIcon /></span><div><h2>Menu</h2>{o.orderType !== 'DELIVERY' && <span>Manage your restaurant menu easily</span>}</div></div>
        <label className="p2-search"><SearchIcon /><input aria-label="Search the menu" placeholder="Search for item..." value={q} onKeyDown={onSearchKey} onChange={(e) => { setQ(e.target.value); setMenuPage(1) }} /></label>
        <button className="btn small" onClick={openDisplayWindow} title="Open the customer display on a second screen">Customer display</button>
        {o.orderType === 'DELIVERY' && !closed && <DeliveryBar orderId={o.id} outletId={outletId} />}
        <div className="p2-view-switch" role="group" aria-label="Menu layout">
          <button className={viewMode === 'grid' ? 'on' : ''} aria-pressed={viewMode === 'grid'} onClick={() => setViewMode('grid')}><GridIcon />Grid</button>
          <button className={viewMode === 'list' ? 'on' : ''} aria-pressed={viewMode === 'list'} onClick={() => setViewMode('list')}><ListIcon />List</button>
        </div>
        <button className="p2-mobile-order" aria-label={showOrder ? 'Return to menu' : `View order, ${lines.length} items`} onClick={() => setShowOrder((shown) => !shown)}>
          {showOrder ? <GridIcon /> : <CartIcon />}{showOrder ? 'Menu' : `Order (${lines.length})`}
        </button>
      </header>

      <div className={'p2-body' + (showOrder ? ' order-open' : '')}>
        <section className="p2-hero" aria-label="Delicious menu, serve happiness">
          <img src="/foods/hero-reference.jpg" alt="Delicious Menu — Serve Happiness" />
        </section>
        <nav className="p2-rail" aria-label="Categories">
          <div className="p2-rail-heading"><GridIcon /><strong>Categories</strong></div>
          <div className="p2-cat-list">
            <button className={'p2-cat all' + (category === 'all' ? ' on' : '')} aria-pressed={category === 'all'} onClick={() => { setCategory('all'); setMenuPage(1) }}><span className="p2-cat-icon" aria-hidden="true"><img src="/foods/category-indian.jpg" alt="" /></span><span>All Items</span></button>
            {cat?.categories.map((c) => {
              const photo = categoryPhoto(c.name)
              return <button key={c.id} draggable={canReorder} onDragStart={(e) => { setDragCat(c.id); e.dataTransfer.effectAllowed = 'move'; e.dataTransfer.setData('text/plain', c.id) }} onDragOver={(e) => { if (dragCat) e.preventDefault() }} onDrop={(e) => { e.preventDefault(); void dropCategory(c.id) }} onDragEnd={() => setDragCat(null)} className={(dragCat === c.id ? 'dragging ' : '') + 'p2-cat' + (category === c.id ? ' on' : '') + (later.has(c.id) ? ' later' : '')} aria-pressed={category === c.id} title={later.has(c.id) ? 'Served ' + later.get(c.id) : undefined} onClick={() => { setCategory(c.id); setMenuPage(1) }}><span className="p2-cat-icon" aria-hidden="true">{photo ? <img src={photo} alt="" /> : categoryIcon(c.name)}</span><span>{c.name}{later.has(c.id) && <small className="p2-cat-later">Not served now</small>}</span></button>
            })}
          </div>
        </nav>

        <section className="p2-main" aria-label="Menu">
          <div className="p2-chips" role="group" aria-label="Show">
            {chip('popular', 'Popular', '')}{chip('veg', 'Veg', '🌿')}{chip('nonveg', 'Non-Veg', '🍗')}
            <div className="p2-more"><button className={'p2-chip' + (filter === 'egg' || filter === 'az' ? ' on' : '')} aria-haspopup="true" aria-expanded={more} onClick={() => setMore((m) => !m)}>More<ChevronIcon /></button>
              {more && <div className="p2-pop menu" role="group" aria-label="More filters"><button onClick={() => { setFilter('egg'); setMenuPage(1); setMore(false) }}>🥚 Egg</button><button onClick={() => { setFilter('az'); setMenuPage(1); setMore(false) }}>🔤 A to Z</button></div>}</div>
          </div>
          <div className="p2-section-heading"><div><span className="p2-section-mark" aria-hidden="true">−</span><h3>{activeCategoryName}</h3><span>{items.length} item{items.length === 1 ? '' : 's'} available</span></div></div>
          {error && <div role="alert" className="alert">{error}</div>}
          {!cat ? <p role="status">Loading menu…</p> : items.length === 0 ? <p className="muted">No items match.</p> : (
            <div ref={menuGridRef} className={`p2-grid ${viewMode}`} aria-label="Menu items" tabIndex={-1}>
              {visibleItems.map((i) => (
              <button key={i.id} className={'p2-card' + (i.id === mostOrdered ? ' top' : '')} disabled={closed || busy || !i.available || later.has(i.categoryId ?? '')} onClick={() => tap(i)}>
                {i.id === mostOrdered && <span className="p2-ribbon"><CrownIcon />Most Ordered</span>}
                <span className="p2-plate"><FoodImage name={i.name} category={activeCategoryName} foodType={i.foodType} className="p2-photo" /></span>
                <span className="p2-card-foot"><span className="p2-card-text"><strong>{dot(i.foodType)}{i.name}</strong><span className="p2-price">{i.variants.length ? 'from ' + rupees(Math.min(...i.variants.map((v) => Number(v.price))).toFixed(2)) : rupees(i.basePrice)}</span>{!i.available && <em>Not available</em>}{i.available && later.has(i.categoryId ?? '') && <em className="p2-later-tag">Served {later.get(i.categoryId ?? '')}</em>}{i.available && !later.has(i.categoryId ?? '') && (() => { const r = runningRuleFor(i, cat?.priceRules, o.orderType, o.tableId, tables.find((x) => x.id === o.tableId)?.areaId); return r ? <em className="p2-rule-tag">{r.scopeType === 'VARIANT' ? r.name : `${r.name} · ${effect(r)}`}</em> : null })()}</span><span className="p2-plus" aria-hidden="true"><PlusIcon /></span></span>
              </button>))}
            </div>)}
          <Pagination page={currentPage} pageSize={pageSize} totalItems={items.length} label="Menu items" onPageChange={setMenuPage} />
        </section>

        <aside className="p2-order" aria-label="Order">
          <div className="p2-order-head"><CartIcon /><h3>Quick Actions</h3><span className="p2-count" aria-label={`${lines.length} lines`}>{lines.length}</span></div>
          <div className="p2-order-body">
            <p className="p2-meta">{orderLabel(o)} · {label} · {o.status === 'BILLED' ? 'Bill generated' : o.status.toLowerCase()}</p>
            {o.orderType === 'DINE_IN' && !closed && o.status === 'OPEN' && free.length > 0
              ? <label className="p2-table"><span className="p2-led" aria-hidden="true" /><span className="sr-only">Move this order to another table</span>
                  <select aria-label="Table" value="" disabled={busy || noNet} title={noNet ? NEEDS_INTERNET_HINT : undefined} onChange={(e) => { if (e.target.value) void moveTo(e.target.value) }}><option value="">{label}</option>{free.map((t) => <option key={t.id} value={t.id}>Move to Table {t.name}</option>)}</select><ChevronIcon /></label>
              : <span className="p2-table static"><span className="p2-led" aria-hidden="true" /><span>{label}</span></span>}
            {ready.length > 0 && <div className="p2-ready-items">
              <button className="p2-ready-toggle" aria-expanded={showReady} onClick={() => setShowReady((shown) => !shown)}>Ready to pick up <span>{ready.length}</span></button>
              {showReady && <ul>{ready.map((i) => <li key={i.id}>{i.quantity} × {i.name}</li>)}</ul>}
            </div>}
            {lines.length === 0 ? <div className="p2-empty-state"><img className="p2-empty-illustration" src="/foods/empty-cloche.jpg" alt="" /><strong>Select items from menu to add in order</strong></div> : (
              <ul className="p2-lines">{lines.map((i) => (
                <li key={i.id}><span className="p2-thumb" aria-hidden="true">{foodIcon(i.name)}</span>
                  <div className="p2-line-main"><strong>{i.name}{i.openItem && <span className="p2-rule-note"> · OPEN</span>}</strong>
                    {i.comboRole === 'HEADER' && <small className="muted">Combo · {partsOf(i.id).map((p) => p.name.split(' · ')[0] + ' ×' + p.quantity).join(', ')}</small>}
                    {(i.modifiers.length > 0 || i.notes) && <small className="muted">{i.modifiers.map((m) => m.name).join(', ')}{i.modifiers.length > 0 && i.notes ? ' · ' : ''}{i.notes ? `“${i.notes}”` : ''}</small>}
                    {i.priceRuleName && <small className="p2-rule-note">{i.priceRuleName}{i.listUnitPrice ? ` · usual price ${rupees(i.listUnitPrice)}` : ''}</small>}
                    <span className="p2-line-price">{rupees(linePrice(i))}</span>
                    {i.kotId && <small className="muted">{i.quantity} × · KOT {i.kotNo}{i.kitchenStatus === 'PREPARING' ? ' · Preparing' : i.kitchenStatus === 'READY' ? ' · ' + READY : i.kitchenStatus === 'SERVED' ? ' · Served' : ''}</small>}</div>
                  {i.openItem && !closed && (role === 'OWNER' || role === 'MANAGER') && <button className="p2-link" disabled={busy || noNet} onClick={() => { setSaving(i.id); setSaveCat(cat?.categories[0]?.id ?? '') }}>Save to menu</button>}
                  {i.kotId ? (!closed && <button className="p2-link" disabled={busy || noNet} title={noNet ? NEEDS_INTERNET_HINT : undefined} onClick={() => cancelLine(i.id, i.name)}>Cancel item</button>) : (
                    <div className="p2-stepper">{i.comboRole === 'HEADER' ? <span aria-label={'Quantity of ' + i.name}>{i.quantity}</span> : <><button aria-label={'Less ' + i.name} disabled={busy || Number(i.quantity) <= 1} onClick={() => setQty(i.id, String(Number(i.quantity) - 1))}>−</button><span aria-label={'Quantity of ' + i.name}>{i.quantity}</span><button aria-label={'More ' + i.name} disabled={busy} onClick={() => setQty(i.id, String(Number(i.quantity) + 1))}>+</button></>}
                      <button className="p2-x" aria-label={'Remove ' + i.name} disabled={busy} onClick={() => removeDraft(i.id)}>×</button></div>)}
                </li>))}</ul>)}
          </div>
          <div className="p2-order-foot">
            {lines.length > 0 && <>
              <div className="p2-sub"><span>Subtotal</span><strong>{rupees(o.subtotal)}</strong></div>
              <div className="p2-total"><span>Total</span><strong>{rupees(o.subtotal)}</strong></div>
              <small className="muted">Tax and charges are added on the bill.</small>
            </>}
            {!closed && <>
              {lines.length === 0 && <button className="p2-view-order" onClick={() => { setShowOrder(false); menuGridRef.current?.focus() }}><CartIcon />View Order (0)</button>}
              {o.status === 'OPEN' && <button className="p2-link" disabled={busy || noNet} title={noNet ? NEEDS_INTERNET_HINT : undefined} onClick={() => setOpenItem(true)}>+ Open item</button>}
              {lines.length > 0 && <button className="p2-clear" disabled={busy || drafts.length === 0} onClick={() => void clearDrafts(drafts.map((d) => d.id))}><TrashIcon />Clear Order</button>}
              {drafts.length > 0 && <button className={'p2-send' + (canBill ? '' : ' solo')} disabled={busy || o.status !== 'OPEN'} onClick={send}>Send to kitchen ({drafts.length})</button>}
              {canBill && lines.length > 0 && <button className="p2-pay" disabled={busy || o.itemCount === 0} onClick={() => setBilling(true)}><CardIcon />Proceed to Pay<ArrowIcon /></button>}
              <div className="p2-foot-links"><button className="p2-link" onClick={() => void leave()}>← Tables</button>{o.status === 'OPEN' && <button className="p2-link" disabled={busy || noNet} title={noNet ? NEEDS_INTERNET_HINT : undefined} onClick={cancelOrder}>Cancel order</button>}</div>
            </>}
            {closed && <><p role="status" className="ok">This order is {o.status.toLowerCase()}.</p><button className="p2-link" onClick={onBack}>← Tables</button></>}
          </div>
        </aside>
      </div>
      {openItem && <OpenItemDialog outletId={outletId} busy={busy} error={error} onCancel={() => setOpenItem(false)} onAdd={(b) => act(async () => { setOrder(await post('/open-items', b)); setOpenItem(false) })} />}
      {saving && <div className="modal" role="dialog" aria-modal="true" aria-label="Save to menu"><div className="panel stack">
        <h3>Save to menu</h3><p className="muted">Adds this item to the menu with its name, price, tax and station. This order line stays as it is.</p>
        {error && <div role="alert" className="alert">{error}</div>}
        <label>Category<select value={saveCat} onChange={(e) => setSaveCat(e.target.value)}>{cat?.categories.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}</select></label>
        <div className="row"><button className="btn primary" disabled={busy || !saveCat} onClick={() => act(async () => { await api(`/orders/${orderId}/items/${saving}/save-as-menu-item`, { method: 'POST', body: JSON.stringify({ categoryId: saveCat }) }); setSaving(null); setSaved('Saved to the menu.') })}>Save</button><button className="btn" onClick={() => setSaving(null)}>Cancel</button></div></div></div>}
      {saved && <p role="status" className="ok">{saved}</p>}
      {picking && cat && <ItemPicker item={picking} groups={cat.groups} onAdd={(v) => addItem(picking, v)} onCancel={() => setPicking(null)} />}
      {pin && <OverrideDialog outletId={outletId} reason={pin.reason} onToken={pin.run} onCancel={() => setPin(null)} />}
    </div>
    </>
  )
}
