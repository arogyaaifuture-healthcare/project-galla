import { useEffect, useRef, useState } from 'react'
import FoodImage from '../components/FoodImage'
import { api, assetUrl, ApiError } from '../lib/api'
import './ownorder.css'

type Mod = { id: string; name: string; price: string }
type Group = { id: string; name: string; minSelect: number; maxSelect: number; modifiers: Mod[] }
type Variant = { id: string; name: string; price: string }
type Item = { id: string; categoryId: string; name: string; price: string; foodType?: string; variants: Variant[]; groupIds: string[]; photo?: string | null; description?: string | null }
type Page = { restaurant: string; outlet: string; open: boolean; closedReason?: string | null; takeaway: boolean; delivery: boolean; minOrder: string; prepMinutes: number; message?: string | null; categories: { id: string; name: string }[]; items: Item[]; groups: Group[] }
type Cart = { key: string; item: Item; variant: Variant | null; mods: Mod[]; quantity: number }
type Sent = { id: string; status: string; message: string; prepMinutes: number; stage?: string | null }
const STEPS = ['Accepted', 'Preparing', 'Ready', 'On the way', 'Done']
const STAGE_AT: Record<string, number> = { ACCEPTED: 0, PREPARING: 1, READY: 2, ON_THE_WAY: 3, DONE: 4 }
const memo = (slug: string) => 'galla.own.' + slug
const remember = (slug: string, id: string | null) => { try { if (id) localStorage.setItem(memo(slug), id); else localStorage.removeItem(memo(slug)) } catch { /* private window: the page still works, it just cannot resume */ } }
const recall = (slug: string) => { try { return localStorage.getItem(memo(slug)) } catch { return null } }
const money = (v: string | number) => '₹' + Number(v).toFixed(2)
const text = (e: unknown) => (e instanceof ApiError ? e.message : 'We could not reach the restaurant. Check your connection and try again.')
const newKey = () => (globalThis.crypto?.randomUUID ? globalThis.crypto.randomUUID() : String(Date.now()) + Math.random().toString(36).slice(2))

/** The restaurant's own ordering page, opened from its link or QR: menu, basket, name and phone, pickup or delivery. No sign-in, no commission. */
export default function OwnOrder({ slug }: { slug: string }) {
  const [page, setPage] = useState<Page | null>(null); const [state, setState] = useState<'loading' | 'ok' | 'gone' | 'error'>('loading')
  const [cart, setCart] = useState<Cart[]>([]); const [cat, setCat] = useState(''); const [picking, setPicking] = useState<Item | null>(null)
  const [pv, setPv] = useState(''); const [pm, setPm] = useState<string[]>([])
  const [type, setType] = useState<'TAKEAWAY' | 'DELIVERY'>('TAKEAWAY'); const [name, setName] = useState(''); const [phone, setPhone] = useState(''); const [address, setAddress] = useState(''); const [note, setNote] = useState('')
  const [website, setWebsite] = useState('')      // hidden field: people never fill it, simple bots do
  const [busy, setBusy] = useState(false); const [err, setErr] = useState<string | null>(null); const [sent, setSent] = useState<Sent | null>(null)
  const seq = useRef(0); const key = useRef(newKey())
  useEffect(() => {
    let live = true
    api<Page>(`/public/order/${encodeURIComponent(slug)}`).then((p) => { if (!live) return; document.title = p.restaurant; setPage(p); setCat(p.categories[0]?.id ?? ''); setType(p.takeaway ? 'TAKEAWAY' : 'DELIVERY'); setState('ok') })
      .catch((e: unknown) => { if (live) setState(e instanceof ApiError && e.status === 404 ? 'gone' : 'error') })
    return () => { live = false }
  }, [slug])
  useEffect(() => {
    if (!sent || sent.status === 'REJECTED' || sent.stage === 'DONE') return
    const t = setInterval(() => { api<Sent>(`/public/order/${encodeURIComponent(slug)}/orders/${sent.id}`).then((s) => { if (s.status !== sent.status || s.stage !== sent.stage) setSent(s) }).catch(() => undefined) }, 7000)
    return () => clearInterval(t)
  }, [sent, slug])
  useEffect(() => {      // the guest reopened the link: show their order again instead of an empty menu
    const id = recall(slug); if (!id) return
    let live = true
    api<Sent>(`/public/order/${encodeURIComponent(slug)}/orders/${id}`).then((s) => { if (!live) return; if (s.status === 'REJECTED' || s.stage === 'DONE') remember(slug, null); else setSent(s) }).catch(() => remember(slug, null))
    return () => { live = false }
  }, [slug])
  if (state === 'loading') return <main className="own-page"><p role="status" className="muted">Loading the menu…</p></main>
  if (state === 'gone') return <main className="own-page"><section className="panel stack"><h1>This ordering page is not available</h1><p role="alert">The link may be old or online ordering may be switched off. Please contact the restaurant.</p></section></main>
  if (state === 'error' || !page) return <main className="own-page"><section className="panel stack"><h1>We could not open the menu</h1><p role="alert">Check your connection and open the link again.</p></section></main>

  const groupsOf = (i: Item) => page.groups.filter((g) => i.groupIds.includes(g.id))
  const unit = (c: Cart) => Number(c.variant ? c.variant.price : c.item.price) + c.mods.reduce((s, m) => s + Number(m.price), 0)
  const total = cart.reduce((s, c) => s + unit(c) * c.quantity, 0)
  const min = Number(page.minOrder)
  function tap(i: Item) { if (i.variants.length === 0 && groupsOf(i).length === 0) add(i, null, []); else { setPicking(i); setPv(i.variants[0]?.id ?? ''); setPm([]) } }
  function add(item: Item, variant: Variant | null, mods: Mod[]) {
    const k = `${item.id}|${variant?.id ?? ''}|${mods.map((m) => m.id).sort().join(',')}`
    const same = cart.find((c) => c.key.startsWith(k + '|'))
    setCart(same ? cart.map((c) => (c === same ? { ...c, quantity: Math.min(99, c.quantity + 1) } : c)) : [...cart, { key: k + '|' + seq.current++, item, variant, mods, quantity: 1 }])
  }
  const setQty = (k: string, d: number) => setCart(cart.map((c) => (c.key === k ? { ...c, quantity: c.quantity + d } : c)).filter((c) => c.quantity > 0 && c.quantity <= 99))
  const groupErr = picking ? groupsOf(picking).find((g) => { const n = pm.filter((id) => g.modifiers.some((m) => m.id === id)).length; return n < g.minSelect || n > g.maxSelect }) : undefined
  const phoneOk = /^(\+?91|0)?[6-9]\d{9}$/.test(phone.replace(/[\s-]/g, ''))
  const ready = page.open && cart.length > 0 && name.trim() && phoneOk && (type === 'TAKEAWAY' || address.trim().length >= 10) && total >= min
  async function send() {
    setBusy(true); setErr(null)
    try {
      const r = await api<Sent>(`/public/order/${encodeURIComponent(slug)}/orders`, { method: 'POST', body: JSON.stringify({ type, name: name.trim(), phone: phone.trim(), address: type === 'DELIVERY' ? address.trim() : undefined, note: note.trim() || undefined, key: key.current, website,
        lines: cart.map((c) => ({ menuItemId: c.item.id, variantId: c.variant?.id, modifierIds: c.mods.map((m) => m.id), quantity: String(c.quantity) })) }) })
      setSent(r); remember(slug, r.id); setCart([]); key.current = newKey()
    } catch (e) { setErr(text(e)) } finally { setBusy(false) }
  }
  if (sent) {
    const at = sent.status === 'ACCEPTED' ? STAGE_AT[sent.stage ?? 'ACCEPTED'] ?? 0 : -1
    const steps = type === 'DELIVERY' ? STEPS : STEPS.filter((x) => x !== 'On the way')
    const done = sent.status === 'REJECTED' || sent.stage === 'DONE'
    return (
      <main className="own-page"><section className="panel stack" role="status"><h1>{sent.status === 'REJECTED' ? 'Order not taken' : sent.stage === 'DONE' ? 'Order complete' : sent.status === 'ACCEPTED' ? 'Order accepted' : 'Order sent'}</h1><p>{sent.message}</p>
        {sent.status === 'ACCEPTED' && <ol className="own-steps" aria-label="Order progress">{steps.map((x) => { const i = STEPS.indexOf(x); return <li key={x} aria-current={i === at ? 'step' : undefined} className={i < at ? 'done' : i === at ? 'now' : ''}>{x}</li> })}</ol>}
        {sent.status === 'PENDING' && <p className="muted">Keep this page open. It updates by itself.</p>}
        {(sent.status !== 'PENDING') && <button className="btn primary" onClick={() => { if (done) remember(slug, null); setSent(null) }}>{sent.status === 'REJECTED' ? 'Back to the menu' : 'Order more'}</button>}</section></main>)
  }
  return (
    <main className="own-page">
      <header className="own-hero"><div className="own-hero-in"><p className="own-kicker">{page.outlet}</p><h1>{page.restaurant}</h1>
        <ul className="own-chips" aria-label="Ordering details">{page.takeaway && <li>🥡 Pickup</li>}{page.delivery && <li>🛵 Delivery</li>}<li>⏱ About {page.prepMinutes} min</li>{Number(page.minOrder) > 0 && <li>Minimum {money(page.minOrder)}</li>}</ul>
        {page.message && <p className="own-note">{page.message}</p>}{!page.open && <p role="alert" className="alert">{page.closedReason}</p>}</div></header>
      <div className={'own-layout' + (cart.length > 0 ? ' has-cart' : '')}><div className="own-menu">
      <nav className="own-cats" aria-label="Categories">{page.categories.map((c) => <button key={c.id} className={'own-cat' + (cat === c.id ? ' on' : '')} aria-pressed={cat === c.id} onClick={() => setCat(c.id)}>{c.name}</button>)}</nav>
      <ul className="plain own-dishes">{page.items.filter((i) => i.categoryId === cat).map((i) => (
        <li key={i.id} className="dish-card"><FoodImage name={i.name} foodType={i.foodType} photo={i.photo ? assetUrl(i.photo) : null} className="dish-photo" />
          <span className="dish-info"><strong>{i.foodType === 'VEG' || i.foodType === 'NON_VEG' || i.foodType === 'EGG' ? <span className={'veg-dot ' + i.foodType.toLowerCase()} role="img" aria-label={i.foodType === 'VEG' ? 'Vegetarian' : i.foodType === 'EGG' ? 'Contains egg' : 'Non-vegetarian'} /> : null}{i.name}</strong>
            <span className="muted">{i.variants.length ? 'from ' + money(Math.min(...i.variants.map((v) => Number(v.price)))) : money(i.price)}</span>{i.description ? <span className="muted" style={{ display: 'block', fontSize: '.8rem' }}>{i.description}</span> : null}</span>
          <button className="own-add" disabled={!page.open} onClick={() => tap(i)} aria-label={'Add ' + i.name}>Add</button></li>))}
      </ul>
      {picking && (
        <div className="modal" role="dialog" aria-modal="true" aria-label={picking.name}><div className="panel stack">
          <h3>{picking.name}</h3>
          {picking.variants.length > 0 && <label>Size<select value={pv} onChange={(e) => setPv(e.target.value)}>{picking.variants.map((v) => <option key={v.id} value={v.id}>{v.name} · {money(v.price)}</option>)}</select></label>}
          {groupsOf(picking).map((g) => <fieldset key={g.id}><legend>{g.name}{g.minSelect > 0 ? ' (required)' : ''}</legend>{g.modifiers.map((m) => <label key={m.id}><input type="checkbox" checked={pm.includes(m.id)} onChange={(e) => setPm(e.target.checked ? [...pm, m.id] : pm.filter((x) => x !== m.id))} /> {m.name} {Number(m.price) > 0 ? '+ ' + money(m.price) : ''}</label>)}</fieldset>)}
          {groupErr && <p role="alert" className="alert">Choose {groupErr.minSelect > 0 ? `${groupErr.minSelect} to ${groupErr.maxSelect}` : `up to ${groupErr.maxSelect}`} for {groupErr.name}.</p>}
          <div className="row"><button className="btn primary" disabled={!!groupErr} onClick={() => { add(picking, picking.variants.find((v) => v.id === pv) ?? null, page.groups.flatMap((g) => g.modifiers).filter((m) => pm.includes(m.id))); setPicking(null) }}>Add to basket</button><button className="btn" onClick={() => setPicking(null)}>Cancel</button></div>
        </div></div>)}
      </div>
      {cart.length > 0 && (
        <aside className="own-basket" id="own-basket"><section className="panel stack" aria-label="Your basket"><h2>Your basket</h2>
          <ul className="plain">{cart.map((c) => <li key={c.key} className="row between"><span>{c.item.name}{c.variant ? ` (${c.variant.name})` : ''}{c.mods.length ? ' + ' + c.mods.map((m) => m.name).join(', ') : ''}</span>
            <span className="row"><button className="btn" aria-label={'Less ' + c.item.name} onClick={() => setQty(c.key, -1)}>−</button><span>{c.quantity}</span><button className="btn" aria-label={'More ' + c.item.name} onClick={() => setQty(c.key, 1)}>+</button></span></li>)}</ul>
          <p><strong>Total at menu prices {money(total)}</strong><br /><span className="muted">Taxes{type === 'DELIVERY' ? ' and any delivery charge' : ''} are added on your final bill. You pay the restaurant when you {type === 'DELIVERY' ? 'receive' : 'collect'} the order.</span></p>
          {min > 0 && total < min && <p role="alert" className="alert">The minimum order is {money(min)}. Please add {money(min - total)} more.</p>}
          {page.takeaway && page.delivery && <fieldset><legend>How do you want it?</legend>
            <label><input type="radio" name="type" checked={type === 'TAKEAWAY'} onChange={() => setType('TAKEAWAY')} /> Pickup</label> <label><input type="radio" name="type" checked={type === 'DELIVERY'} onChange={() => setType('DELIVERY')} /> Home delivery</label></fieldset>}
          <label>Your name<input value={name} maxLength={60} autoComplete="name" onChange={(e) => setName(e.target.value)} /></label>
          <label>Mobile number<input value={phone} maxLength={20} inputMode="tel" autoComplete="tel" onChange={(e) => setPhone(e.target.value)} /></label>
          {phone && !phoneOk && <p role="alert" className="alert">Please enter a 10 digit mobile number.</p>}
          {type === 'DELIVERY' && <label>Full delivery address<textarea rows={3} maxLength={300} autoComplete="street-address" value={address} onChange={(e) => setAddress(e.target.value)} /></label>}
          <label>Anything else? (optional)<input value={note} maxLength={200} onChange={(e) => setNote(e.target.value)} /></label>
          <div style={{ position: 'absolute', left: '-9999px' }} aria-hidden="true"><label>Website<input tabIndex={-1} autoComplete="off" value={website} onChange={(e) => setWebsite(e.target.value)} /></label></div>
          {err && <p role="alert" className="alert">{err}</p>}
          <button className="btn primary" disabled={busy || !ready} onClick={() => void send()}>{busy ? 'Sending…' : 'Send order'}</button>
        </section></aside>)}
      </div>
      {cart.length > 0 && <a className="own-cartbar" href="#own-basket">View basket · {cart.reduce((n, c) => n + c.quantity, 0)} {cart.reduce((n, c) => n + c.quantity, 0) === 1 ? 'item' : 'items'} · {money(total)}</a>}
    </main>
  )
}
