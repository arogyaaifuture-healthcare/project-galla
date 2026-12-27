import { useEffect, useRef, useState } from 'react'
import FoodImage from '../components/FoodImage'
import { api, assetUrl, ApiError } from '../lib/api'

type Mod = { id: string; name: string; price: string }
type Group = { id: string; name: string; minSelect: number; maxSelect: number; modifiers: Mod[] }
type Variant = { id: string; name: string; price: string }
type Item = { id: string; categoryId: string; name: string; price: string; foodType?: string; variants: Variant[]; groupIds: string[]; photo?: string | null; description?: string | null }
type Menu = { restaurant: string; outlet: string; table: string; mode: string; categories: { id: string; name: string }[]; items: Item[]; groups: Group[] }
type Cart = { key: string; item: Item; variant: Variant | null; mods: Mod[]; quantity: number; notes: string }
type Sent = { id: string; status: string; message: string }
const money = (v: string | number) => '₹' + Number(v).toFixed(2)
const text = (e: unknown) => (e instanceof ApiError ? e.message : 'We could not reach the restaurant. Check your connection and try again.')

/** What a guest sees after scanning the QR on the table: the menu, a basket, and an order button. No sign-in. */
export default function GuestMenu({ token }: { token: string }) {
  const [menu, setMenu] = useState<Menu | null>(null); const [state, setState] = useState<'loading' | 'ok' | 'off' | 'error'>('loading'); const [offMsg, setOffMsg] = useState('')
  const [cart, setCart] = useState<Cart[]>([]); const [cat, setCat] = useState<string>(''); const [picking, setPicking] = useState<Item | null>(null)
  const [pv, setPv] = useState<string>(''); const [pm, setPm] = useState<string[]>([]); const [pn, setPn] = useState('')
  const [name, setName] = useState(''); const [note, setNote] = useState(''); const [busy, setBusy] = useState(false); const [err, setErr] = useState<string | null>(null); const [sent, setSent] = useState<Sent | null>(null)
  const seq = useRef(0)
  useEffect(() => {
    let live = true; document.title = 'Menu'
    api<Menu>(`/public/table/${encodeURIComponent(token)}`).then((m) => { if (live) { setMenu(m); setCat(m.categories[0]?.id ?? ''); setState('ok') } })
      .catch((e: unknown) => { if (!live) return; if (e instanceof ApiError && (e.status === 404 || e.status === 409)) { setOffMsg(e.status === 404 ? 'This QR code is not valid. Please ask the staff.' : e.message); setState('off') } else setState('error') })
    return () => { live = false }
  }, [token])
  useEffect(() => {   // after sending: watch for the staff's answer
    if (!sent || sent.status !== 'PENDING') return
    const t = setInterval(() => { api<Sent>(`/public/table/${encodeURIComponent(token)}/orders/${sent.id}`).then((s) => { if (s.status !== sent.status) setSent(s) }).catch(() => undefined) }, 5000)
    return () => clearInterval(t)
  }, [sent, token])
  if (state === 'loading') return <main className="stage"><p role="status" className="muted">Loading the menu…</p></main>
  if (state === 'off') return <main className="stage"><section className="panel stack"><h1>Ordering from the table</h1><p role="alert">{offMsg}</p></section></main>
  if (state === 'error' || !menu) return <main className="stage"><section className="panel stack"><h1>We could not open the menu</h1><p role="alert">Check your connection and scan the QR again.</p></section></main>
  const groupsOf = (i: Item) => menu.groups.filter((g) => i.groupIds.includes(g.id))
  const unit = (c: Cart) => Number(c.variant ? c.variant.price : c.item.price) + c.mods.reduce((s, m) => s + Number(m.price), 0)
  const total = cart.reduce((s, c) => s + unit(c) * c.quantity, 0)
  function tap(i: Item) { if (i.variants.length === 0 && groupsOf(i).length === 0) add(i, null, [], ''); else { setPicking(i); setPv(i.variants[0]?.id ?? ''); setPm([]); setPn('') } }
  function add(item: Item, variant: Variant | null, mods: Mod[], notes: string) {
    const key = `${item.id}|${variant?.id ?? ''}|${mods.map((m) => m.id).sort().join(',')}|${notes}`
    const same = cart.find((c) => c.key === key)
    setCart(same ? cart.map((c) => (c.key === key ? { ...c, quantity: Math.min(99, c.quantity + 1) } : c)) : [...cart, { key: key + '|' + seq.current++, item, variant, mods, quantity: 1, notes }])
  }
  const setQty = (key: string, d: number) => setCart(cart.map((c) => (c.key === key ? { ...c, quantity: c.quantity + d } : c)).filter((c) => c.quantity > 0 && c.quantity <= 99))
  const groupErr = picking ? groupsOf(picking).find((g) => { const n = pm.filter((id) => g.modifiers.some((m) => m.id === id)).length; return n < g.minSelect || n > g.maxSelect }) : undefined
  async function send() {
    setBusy(true); setErr(null)
    try {
      const r = await api<Sent>(`/public/table/${encodeURIComponent(token)}/orders`, { method: 'POST', body: JSON.stringify({ guestName: name.trim() || undefined, note: note.trim() || undefined,
        lines: cart.map((c) => ({ menuItemId: c.item.id, variantId: c.variant?.id, modifierIds: c.mods.map((m) => m.id), quantity: String(c.quantity), notes: c.notes || undefined })) }) })
      setSent(r); setCart([])
    } catch (e) { setErr(text(e)) } finally { setBusy(false) }
  }
  if (sent) return (
    <main className="stage"><section className="panel stack" role="status"><h1>{sent.status === 'REJECTED' ? 'Order not taken' : 'Order sent'}</h1><p>{sent.message}</p>
      {sent.status !== 'PENDING' && <button className="btn primary" onClick={() => setSent(null)}>{sent.status === 'REJECTED' ? 'Back to the menu' : 'Order more'}</button>}</section></main>)
  return (
    <main className="stage">
      <header><h1>{menu.restaurant}</h1><p className="muted">{menu.outlet} · Table {menu.table}</p></header>
      <nav className="row wrap" aria-label="Categories">{menu.categories.map((c) => <button key={c.id} className={'btn' + (cat === c.id ? ' primary' : '')} aria-pressed={cat === c.id} onClick={() => setCat(c.id)}>{c.name}</button>)}</nav>
      <ul className="plain">{menu.items.filter((i) => i.categoryId === cat).map((i) => (
        <li key={i.id} className="dish-card"><FoodImage name={i.name} foodType={i.foodType} photo={i.photo ? assetUrl(i.photo) : null} className="dish-photo" />
          <span className="dish-info"><strong>{i.foodType === 'VEG' || i.foodType === 'NON_VEG' || i.foodType === 'EGG' ? <span className={'veg-dot ' + i.foodType.toLowerCase()} role="img" aria-label={i.foodType === 'VEG' ? 'Vegetarian' : i.foodType === 'EGG' ? 'Contains egg' : 'Non-vegetarian'} /> : null}{i.name}</strong>
            <span className="muted">{i.variants.length ? 'from ' + money(Math.min(...i.variants.map((v) => Number(v.price)))) : money(i.price)}</span>{i.description ? <span className="muted" style={{ display: 'block', fontSize: '.8rem' }}>{i.description}</span> : null}</span>
          <button className="btn" aria-label={'Add ' + i.name} onClick={() => tap(i)}>Add</button></li>))}
      </ul>
      {picking && (
        <div className="modal" role="dialog" aria-modal="true" aria-label={picking.name}><div className="panel stack">
          <h3>{picking.name}</h3>
          {picking.variants.length > 0 && <label>Size<select value={pv} onChange={(e) => setPv(e.target.value)}>{picking.variants.map((v) => <option key={v.id} value={v.id}>{v.name} · {money(v.price)}</option>)}</select></label>}
          {groupsOf(picking).map((g) => <fieldset key={g.id}><legend>{g.name}{g.minSelect > 0 ? ' (required)' : ''}</legend>{g.modifiers.map((m) => <label key={m.id}><input type="checkbox" checked={pm.includes(m.id)} onChange={(e) => setPm(e.target.checked ? [...pm, m.id] : pm.filter((x) => x !== m.id))} /> {m.name}{Number(m.price) > 0 ? ` +${money(m.price)}` : ''}</label>)}</fieldset>)}
          <label>Note for the kitchen<input value={pn} maxLength={200} onChange={(e) => setPn(e.target.value)} /></label>
          {groupErr && <p role="alert" className="alert">Choose {groupErr.minSelect > 0 ? `${groupErr.minSelect} to ${groupErr.maxSelect}` : `up to ${groupErr.maxSelect}`} for {groupErr.name}.</p>}
          <div className="row"><button className="btn primary" disabled={!!groupErr} onClick={() => { add(picking, picking.variants.find((v) => v.id === pv) ?? null, menu.groups.flatMap((g) => g.modifiers).filter((m) => pm.includes(m.id)), pn.trim()); setPicking(null) }}>Add to basket</button><button className="btn" onClick={() => setPicking(null)}>Cancel</button></div>
        </div></div>)}
      {cart.length > 0 && (
        <section className="panel stack" aria-label="Your basket"><h2>Your basket</h2>
          <ul className="plain">{cart.map((c) => <li key={c.key} className="row between"><span>{c.item.name}{c.variant ? ` (${c.variant.name})` : ''}{c.mods.length ? ' + ' + c.mods.map((m) => m.name).join(', ') : ''}{c.notes ? ` – ${c.notes}` : ''}</span>
            <span className="row"><button className="btn" aria-label={'Less ' + c.item.name} onClick={() => setQty(c.key, -1)}>−</button><span>{c.quantity}</span><button className="btn" aria-label={'More ' + c.item.name} onClick={() => setQty(c.key, 1)}>+</button></span></li>)}</ul>
          <p><strong>Total at menu prices {money(total)}</strong><br /><span className="muted">Taxes and any discount are on your final bill.</span></p>
          <label>Your name (optional)<input value={name} maxLength={60} onChange={(e) => setName(e.target.value)} /></label>
          <label>Anything else? (optional)<input value={note} maxLength={200} onChange={(e) => setNote(e.target.value)} /></label>
          {err && <p role="alert" className="alert">{err}</p>}
          <button className="btn primary" disabled={busy} onClick={() => void send()}>{busy ? 'Sending…' : 'Send order'}</button>
        </section>)}
    </main>
  )
}
