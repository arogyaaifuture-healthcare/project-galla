import { useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { shrinkToJpeg, turnJpeg } from '../lib/resizeImage'
import { pdfToJpegPages } from '../lib/pdfPages'

type Draft = { categories: { name: string; items: { name: string; price: string | number; foodType: string | null; check?: boolean; description?: string | null }[] }[]; itemCount: number }
type Existing = { id: string; categoryId: string; name: string; basePrice: string; active: boolean; version: number }
/** kind: a new dish, a price change for a dish already on the menu, or a dish that is left alone (same price, switched off, or the name is not unique). note: why a line is not ticked or needs a look. check: the reader was unsure of it. */
type Line = { key: string; page: number; description: string; category: string; name: string; price: string; foodType: string; keep: boolean; check: boolean; note: string; kind: 'new' | 'update' | 'same'; existingId?: string; version?: number; was?: string }
const MAX_PAGES = 10
const norm = (s: string) => s.toLowerCase().replace(/\s+/g, ' ').trim()
const isPdf = (f: File) => f.type === 'application/pdf' || /\.pdf$/i.test(f.name)
const money = (v: string | number) => '₹' + Number(v).toLocaleString('en-IN', { maximumFractionDigits: 2 })
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const toBase64 = (b: Blob) => new Promise<string>((res, rej) => { const r = new FileReader(); r.onload = () => res(String(r.result).split(',')[1] ?? ''); r.onerror = () => rej(new Error('read')); r.readAsDataURL(b) })
const preview = (b: Blob) => { try { return URL.createObjectURL(b) } catch { return '' } }

/**
 * How one printed line meets the menu that already exists. A new dish is added. A dish with the same name and a different price gets its price updated (and nothing else).
 * The same price, a switched-off dish or several dishes with one name are left alone.
 */
function classify(category: string, name: string, price: string | number, check: boolean, items: Existing[], cats: { id: string; name: string }[], touched: Set<string>):
  Pick<Line, 'kind' | 'keep' | 'note' | 'existingId' | 'version' | 'was'> {
  const same = items.filter((i) => norm(i.name) === norm(name))
  const cid = cats.find((c) => norm(c.name) === norm(category))?.id
  const inCat = cid ? same.filter((i) => i.categoryId === cid) : []
  const pool = inCat.length > 0 ? inCat : same
  if (pool.length === 0) return { kind: 'new', keep: true, note: '' }
  if (pool.length > 1) return { kind: 'same', keep: false, note: 'Several dishes have this name: left alone' }
  const m = pool[0]
  if (!m.active) return { kind: 'same', keep: false, note: 'Switched off on your menu: left alone' }
  if (Number(m.basePrice) === Number(price)) return { kind: 'same', keep: false, note: 'Already on your menu, same price' }
  if (touched.has(m.id)) return { kind: 'update', keep: false, note: 'Seen twice with different prices: pick one', existingId: m.id, version: m.version, was: m.basePrice }
  touched.add(m.id)
  return { kind: 'update', keep: !check, note: check ? 'Hard to read: check, then tick to update' : `Price ${money(m.basePrice)} → ${money(price)}`, existingId: m.id, version: m.version, was: m.basePrice }
}

/** Menu tools → Photo to menu: the AI reads pictures or a PDF of a printed menu into a draft. The owner reviews every line; nothing is saved until the button is pressed. */
export default function PhotoToMenu({ outletId, onDone }: { outletId: string; onDone: () => void }) {
  const [available, setAvailable] = useState<boolean | null>(null); const [lines, setLines] = useState<Line[] | null>(null)
  const [progress, setProgress] = useState(''); const [busy, setBusy] = useState(false); const [err, setErr] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null)
  const [pages, setPages] = useState<string[]>([]); const urls = useRef<string[]>([])
  const blobsRef = useRef<{ label: string; blob: Blob }[]>([]); const ctx = useRef<{ items: Existing[]; cats: { id: string; name: string }[] }>({ items: [], cats: [] })
  useEffect(() => { api<{ available: boolean }>('/menu/photo-import/status').then((s) => setAvailable(s.available)).catch(() => setAvailable(false)) }, [])
  useEffect(() => () => { urls.current.forEach((u) => { try { URL.revokeObjectURL(u) } catch { /* nothing to free */ } }) }, [])
  const forget = () => { urls.current.forEach((u) => { try { URL.revokeObjectURL(u) } catch { /* nothing to free */ } }); urls.current = []; blobsRef.current = []; setPages([]) }

  /** The lines of one page. others are the lines already read from the other pages, so a dish seen twice is only ticked once. */
  function linesFor(n: number, d: Draft, others: Line[]): Line[] {
    const seen = new Set(others.map((l) => `${norm(l.category)}|${norm(l.name)}|${Number(l.price)}`)); const touched = new Set(others.map((l) => l.existingId).filter((x): x is string => !!x))
    const out: Line[] = []
    d.categories.forEach((c, ci) => c.items.forEach((i, ii) => {
      const sig = `${norm(c.name)}|${norm(i.name)}|${Number(i.price)}`, twice = seen.has(sig); seen.add(sig)
      const base = { key: `${n}-${ci}-${ii}-${Date.now()}`, page: n, description: (i.description ?? '').trim(), category: c.name, name: i.name, price: String(i.price), foodType: i.foodType ?? 'NA', check: !!i.check }
      out.push(twice ? { ...base, keep: false, note: 'Read twice', kind: 'same' } : { ...base, ...classify(c.name, i.name, i.price, !!i.check, ctx.current.items, ctx.current.cats, touched) })
    }))
    return out
  }
  const readPage = (n: number) => blobsRef.current[n].blob && toBase64(blobsRef.current[n].blob).then((b64) => api<Draft>('/menu/photo-import', { method: 'POST', body: JSON.stringify({ mediaType: 'image/jpeg', imageBase64: b64 }) }))

  /** Pictures and PDFs, one or several. Every page is read in turn. */
  async function pick(files: File[]) {
    if (files.length === 0) return
    setBusy(true); setErr(null); setOk(null); setLines(null); forget()
    const problems: string[] = []; const blobs: { label: string; blob: Blob }[] = []
    try {
      for (const f of files) {
        if (blobs.length >= MAX_PAGES) { problems.push(`Only the first ${MAX_PAGES} pages are read at a time.`); break }
        try {
          setProgress(isPdf(f) ? `Opening ${f.name}…` : '')
          const got = isPdf(f) ? await pdfToJpegPages(f) : [await shrinkToJpeg(f, 1600, 0.72, true)]
          got.forEach((b, i) => blobs.push({ label: got.length > 1 ? `${f.name} (page ${i + 1})` : f.name, blob: b }))
        } catch { problems.push(`"${f.name}" could not be opened here. Please use a JPG, PNG, WebP or PDF.`) }
      }
      if (blobs.length === 0) { setErr(problems[0] ?? 'That file could not be used. Please try another one.'); return }
      blobsRef.current = blobs.slice(0, MAX_PAGES)
      const shown = blobs.slice(0, MAX_PAGES).map((b) => preview(b.blob)).filter(Boolean); urls.current = shown; setPages(shown)
      const [items, cats] = await Promise.all([
        (async () => { try { const l = await api<Existing[]>(`/menu/items?outletId=${outletId}`); return Array.isArray(l) ? l : [] } catch { return [] as Existing[] } })(),
        (async () => { try { const l = await api<{ id: string; name: string }[]>(`/menu/categories?outletId=${outletId}`); return Array.isArray(l) ? l : [] } catch { return [] as { id: string; name: string }[] } })(),
      ])
      ctx.current = { items, cats }
      const all: Line[] = []
      for (const [n, b] of blobs.entries()) {
        setProgress(blobs.length > 1 ? `Reading page ${n + 1} of ${blobs.length}…` : '')
        try { all.push(...linesFor(n, (await readPage(n)) as Draft, all)) } catch (e) { if (blobs.length === 1) throw e; problems.push(`${b.label}: ${msg(e)}`) }
      }
      if (all.length === 0) setErr('We could not find any dishes in that picture. If it is sideways or upside down, use Turn below the picture, or try a clearer, closer photo of one page.')
      else setLines(all)
      if (problems.length > 0) setErr(problems.length === 1 ? problems[0] : `${problems.length} pages could not be used. ${problems[0]}`)
    } catch (e) { setErr(e instanceof ApiError ? e.message : 'That picture could not be used. Please try another one.') } finally { setBusy(false); setProgress('') }
  }
  /** A photo taken sideways or upside down: turn that page a quarter turn clockwise and read it again. Only that page's lines are replaced; edits to other pages stay. */
  async function turn(n: number) {
    setBusy(true); setErr(null); setOk(null)
    try {
      setProgress(`Turning and reading page ${n + 1}…`)
      const turned = await turnJpeg(blobsRef.current[n].blob, 1)
      const d = (await (async () => { const old = blobsRef.current[n]; blobsRef.current[n] = { ...old, blob: turned }; try { return await readPage(n) } catch (e) { blobsRef.current[n] = old; throw e } })()) as Draft
      const url = preview(turned); if (url) { try { URL.revokeObjectURL(urls.current[n]) } catch { /* nothing to free */ } urls.current[n] = url; setPages([...urls.current]) }
      setLines((ls) => { const others = (ls ?? []).filter((l) => l.page !== n); const fresh = linesFor(n, d, others); const merged = [...others, ...fresh].sort((x, y) => x.page - y.page); return merged.length > 0 ? merged : null })
      if (d.categories.every((c) => c.items.length === 0)) setErr('Still no dishes found on that page. Try turning it again, or take a clearer, closer photo.')
    } catch (e) { setErr(msg(e)) } finally { setBusy(false); setProgress('') }
  }
  const upd = (key: string, p: Partial<Line>) => setLines((ls) => ls && ls.map((l) => (l.key === key ? { ...l, ...p } : l)))
  const valid = (l: Line) => l.name.trim().length > 0 && /^\d{1,8}(\.\d{1,2})?$/.test(l.price.trim())
  const chosen = (lines ?? []).filter((l) => l.keep)
  const bad = chosen.filter((l) => !valid(l)).length

  const adds = chosen.filter((l) => l.kind === 'new'); const changes = chosen.filter((l) => l.kind === 'update' && Number(l.price) !== Number(l.was))
  const label = [adds.length > 0 ? `Add ${adds.length} ${adds.length === 1 ? 'item' : 'items'}` : '', changes.length > 0 ? `${adds.length > 0 ? 'update' : 'Update'} ${changes.length} ${changes.length === 1 ? 'price' : 'prices'}` : ''].filter(Boolean).join(' and ') + (changes.length === 0 ? ' to menu' : '')

  async function save() {
    if (!lines || bad > 0) return
    setBusy(true); setErr(null); let made = 0, changed = 0
    try {
      const existing = await api<{ id: string; name: string }[]>(`/menu/categories?outletId=${outletId}`)
      const ids = new Map(existing.map((c) => [c.name.toLowerCase(), c.id]))
      for (const l of chosen) {
        if (l.kind === 'update') {
          // Only the price is sent: the name, section, type and availability of the dish stay as they are.
          if (l.existingId && Number(l.price) !== Number(l.was)) { await api(`/menu/items/${l.existingId}`, { method: 'PATCH', body: JSON.stringify({ basePrice: l.price.trim(), version: l.version }) }); changed++ }
        } else {
          let cid = ids.get(l.category.toLowerCase())
          if (!cid) { const c = await api<{ id: string }>('/menu/categories', { method: 'POST', body: JSON.stringify({ outletId, name: l.category.slice(0, 80) }) }); cid = c.id; ids.set(l.category.toLowerCase(), cid) }
          await api('/menu/items', { method: 'POST', body: JSON.stringify({ outletId, categoryId: cid, name: l.name.trim(), basePrice: l.price.trim(), foodType: l.foodType, ...(l.description.trim() ? { description: l.description.trim() } : {}) }) })
          made++
        }
        setLines((ls) => ls && ls.filter((x) => x.key !== l.key))
      }
      setLines(null); forget()
      setOk([made > 0 ? `Added ${made} ${made === 1 ? 'item' : 'items'} to your menu.` : '', changed > 0 ? `Updated ${changed} ${changed === 1 ? 'price' : 'prices'}.` : ''].filter(Boolean).join(' ') || 'Nothing needed changing.'); onDone()
    } catch (e) { setErr(`${msg(e)} ${made + changed > 0 ? `${made + changed} were saved before this stopped; the rest are still listed below.` : ''}`.trim()); if (made + changed > 0) onDone() } finally { setBusy(false) }
  }

  return (
    <section className="menu-tools-card" aria-label="Photo to menu">
      <div className="menu-tools-card-heading"><div><p className="menu-tools-eyebrow">AI HELPER</p><h3>Photo to menu</h3></div></div>
      <p className="muted">Choose your menu as photos (one or several pages, or take them with your phone camera) or as a PDF. Galla copies the dishes and prices exactly as printed, and never guesses a missing price. A dish already on your menu keeps everything except its price, which is updated only if the new menu shows a different one. You check every line before anything changes.</p>
      {available === false && <p role="status" className="muted">The AI helper is not switched on for this server yet, so this cannot read photos. You can still add items by hand or import a spreadsheet below.</p>}
      {err && <p role="alert" className="alert">{err}</p>}{ok && <p role="status" className="ok">{ok}</p>}
      {available && <label>Menu photo<input type="file" accept="image/*,application/pdf,.pdf" multiple disabled={busy} onChange={(e) => { void pick([...(e.target.files ?? [])]); e.target.value = '' }} /></label>}
      {busy && !lines && <p role="status" className="muted">{progress || 'Reading your menu…'} This can take up to a minute.</p>}
      {pages.length > 0 && <div style={{ display: 'flex', gap: 12, overflowX: 'auto', padding: '4px 0' }} aria-label="Your pages">{pages.map((u, i) => <div key={i} style={{ flex: '0 0 auto', textAlign: 'center' }}><a href={u} target="_blank" rel="noreferrer"><img src={u} alt={`Menu page ${i + 1}`} style={{ height: 96, borderRadius: 8, border: '1px solid #ddd' }} /></a><div><button type="button" className="btn" disabled={busy} onClick={() => void turn(i)} aria-label={`Turn page ${i + 1} and read it again`}>↻ Turn</button></div></div>)}</div>}
      {pages.length > 0 && <p className="muted" style={{ fontSize: '.8rem' }}>Sideways or upside down? Press Turn under the picture. It turns that page a quarter turn and reads it again.</p>}
      {lines && lines.length > 0 && <>
        <p className="muted">Check the names and prices. Lines marked <b>Check</b> were hard to read. A dish already on your menu is updated only when its price is different, and only the price changes. Same-price dishes, and dishes read twice, are left alone. Where a dish has sizes, each size is its own line. Prices are the ones printed, before any tax.</p>
        <div style={{ overflowX: 'auto' }}><table className="table"><thead><tr><th>Add</th><th>Section</th><th>Dish</th><th>Price (₹)</th><th>Type</th></tr></thead>
          <tbody>{lines.map((l) => <tr key={l.key} style={l.check && l.keep ? { background: '#fff4d6' } : undefined}>
            <td><input type="checkbox" checked={l.keep} disabled={l.kind === 'same'} onChange={(e) => upd(l.key, { keep: e.target.checked })} aria-label={`Add ${l.name}`} />{(l.check || l.note) && <div className="muted" style={{ fontSize: '.75rem', fontWeight: 700 }}>{l.note || 'Check'}</div>}</td>
            <td><input value={l.category} maxLength={80} onChange={(e) => upd(l.key, { category: e.target.value })} aria-label={`Section for ${l.name}`} /></td>
            <td><input value={l.name} maxLength={120} onChange={(e) => upd(l.key, { name: e.target.value })} aria-label={`Name of ${l.name}`} />{l.kind === 'new' && <input value={l.description} maxLength={300} placeholder="Description (optional)" onChange={(e) => upd(l.key, { description: e.target.value })} aria-label={`Description of ${l.name}`} style={{ marginTop: 4, fontSize: '.85rem' }} />}</td>
            <td><input value={l.price} inputMode="decimal" onChange={(e) => upd(l.key, { price: e.target.value })} aria-label={`Price of ${l.name}`} aria-invalid={l.keep && !valid(l)} />{l.kind === 'update' && l.was !== undefined && <div className="muted" style={{ fontSize: '.75rem' }}>was {money(l.was)}</div>}</td>
            <td><select value={l.foodType} onChange={(e) => upd(l.key, { foodType: e.target.value })} aria-label={`Type of ${l.name}`}><option value="VEG">Veg</option><option value="NON_VEG">Non-veg</option><option value="EGG">Egg</option><option value="NA">Not set</option></select></td></tr>)}</tbody></table></div>
        {bad > 0 && <p role="alert" className="alert">{bad} {bad === 1 ? 'line has' : 'lines have'} a missing name or a price that is not a number. Fix or untick {bad === 1 ? 'it' : 'them'}.</p>}
        <div className="row"><button className="btn primary" disabled={busy || bad > 0 || adds.length + changes.length === 0} onClick={() => void save()}>{label}</button>
          <button className="btn" disabled={busy} onClick={() => { setLines(null); forget() }}>Discard</button></div></>}
    </section>)
}
