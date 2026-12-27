import { useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { shrinkToJpeg } from '../../lib/resizeImage'
import { pdfToJpegPages } from '../../lib/pdfPages'

type Draft = { lines: { name: string; quantity: string | number; unit: string; unitPrice: string | number | null; check?: boolean }[]; lineCount: number }
type Unit = { code: string; name: string; family: string; baseCode: string | null }
type Existing = { id: string; name: string; baseUnit: string; purchaseUnit: string; onHand: string; avgCostKnown: boolean; active: boolean; trackStock: boolean }
/** kind: a new item (made, then its stock set), stock added to an item you already have, or a line that is left alone. */
type Line = { key: string; name: string; quantity: string; unit: string; price: string; keep: boolean; check: boolean; note: string; kind: 'new' | 'add' | 'skip'; existing?: Existing }
const MAX_PAGES = 10
const norm = (s: string) => s.toLowerCase().replace(/\s+/g, ' ').trim()
const isPdf = (f: File) => f.type === 'application/pdf' || /\.pdf$/i.test(f.name)
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const toBase64 = (b: Blob) => new Promise<string>((res, rej) => { const r = new FileReader(); r.onload = () => res(String(r.result).split(',')[1] ?? ''); r.onerror = () => rej(new Error('read')); r.readAsDataURL(b) })
const preview = (b: Blob) => { try { return URL.createObjectURL(b) } catch { return '' } }
const num = (s: string) => Number(s.trim())
const validQty = (l: Line) => l.quantity.trim() !== '' && Number.isFinite(num(l.quantity)) && num(l.quantity) > 0
const validPrice = (l: Line) => l.price.trim() === '' || (Number.isFinite(num(l.price)) && num(l.price) >= 0)
const valid = (l: Line, units: Unit[]) => l.name.trim() !== '' && validQty(l) && validPrice(l) && units.some((u) => u.code === l.unit)

/**
 * How one line on the paper meets the stock you already have.
 * A name that is new becomes a new item. A name you already have gets the quantity added, if the unit fits that item. Anything else is left alone for you to look at.
 */
function classify(name: string, unit: string, check: boolean, items: Existing[], units: Unit[], seen: Set<string>): Pick<Line, 'kind' | 'keep' | 'note' | 'existing'> {
  const u = units.find((x) => x.code === unit)
  const same = items.filter((i) => norm(i.name) === norm(name))
  if (!u) return { kind: same.length === 1 ? 'add' : 'new', keep: false, note: 'Choose the unit first', existing: same[0] }
  if (same.length > 1) return { kind: 'skip', keep: false, note: 'Several items have this name: left alone' }
  if (seen.has(norm(name))) return { kind: same.length ? 'add' : 'new', keep: false, note: 'Seen twice on the paper: tick only one', existing: same[0] }
  seen.add(norm(name))
  if (same.length === 0) return { kind: 'new', keep: !check, note: check ? 'Hard to read: check, then tick' : 'New item' }
  const it = same[0]
  if (!it.active) return { kind: 'skip', keep: false, note: 'Switched off in your stock: left alone', existing: it }
  if (!it.trackStock) return { kind: 'skip', keep: false, note: 'Stock is not tracked for this item: left alone', existing: it }
  const fits = u.family === 'PACK' ? u.code === it.purchaseUnit : u.baseCode === it.baseUnit
  if (!fits) return { kind: 'skip', keep: false, note: `Unit does not fit (this item is counted in ${it.baseUnit}${it.purchaseUnit !== it.baseUnit ? ` or ${it.purchaseUnit}` : ''}): left alone`, existing: it }
  return { kind: 'add', keep: !check, note: check ? 'Hard to read: check, then tick' : 'Adds to what you have', existing: it }
}

/** Stock → Import → Photo to stock: the AI reads a stock list or purchase bill (pictures or PDF) into a draft. You review every line; nothing is saved until the button is pressed. */
export default function PhotoToStock({ outletId, onDone }: { outletId: string; onDone: () => void }) {
  const [available, setAvailable] = useState<boolean | null>(null); const [lines, setLines] = useState<Line[] | null>(null); const [units, setUnits] = useState<Unit[]>([])
  const [progress, setProgress] = useState(''); const [busy, setBusy] = useState(false); const [err, setErr] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null)
  const [pages, setPages] = useState<string[]>([]); const urls = useRef<string[]>([]); const items = useRef<Existing[]>([])
  useEffect(() => { api<{ available: boolean }>('/inventory/photo-import/status').then((s) => setAvailable(s.available)).catch(() => setAvailable(false)) }, [])
  useEffect(() => { api<Unit[]>('/inventory/units').then((u) => setUnits(Array.isArray(u) ? u : [])).catch(() => undefined) }, [])
  useEffect(() => () => { urls.current.forEach((u) => { try { URL.revokeObjectURL(u) } catch { /* nothing to free */ } }) }, [])
  const forget = () => { urls.current.forEach((u) => { try { URL.revokeObjectURL(u) } catch { /* nothing to free */ } }); urls.current = []; setPages([]) }

  async function pick(files: File[]) {
    if (files.length === 0) return
    setBusy(true); setErr(null); setOk(null); setLines(null); forget()
    const problems: string[] = []; const blobs: { blob: Blob }[] = []
    try {
      for (const f of files) {
        if (blobs.length >= MAX_PAGES) { problems.push(`Only the first ${MAX_PAGES} pages are read at a time.`); break }
        try {
          setProgress(isPdf(f) ? `Opening ${f.name}…` : '')
          const got = isPdf(f) ? await pdfToJpegPages(f) : [await shrinkToJpeg(f, 1600, 0.72, true)]
          got.forEach((b) => blobs.push({ blob: b }))
        } catch { problems.push(`"${f.name}" could not be opened here. Please use a JPG, PNG, WebP or PDF.`) }
      }
      if (blobs.length === 0) { setErr(problems[0] ?? 'That file could not be used. Please try another one.'); return }
      const shown = blobs.slice(0, MAX_PAGES).map((b) => preview(b.blob)).filter(Boolean); urls.current = shown; setPages(shown)
      const [existing, unitList] = await Promise.all([
        (async () => { try { const l = await api<Existing[]>(`/inventory/items?outletId=${outletId}`); return Array.isArray(l) ? l : [] } catch { return [] as Existing[] } })(),
        units.length > 0 ? Promise.resolve(units) : (async () => { try { const l = await api<Unit[]>('/inventory/units'); return Array.isArray(l) ? l : [] } catch { return [] as Unit[] } })(),
      ])
      if (units.length === 0) setUnits(unitList)
      items.current = existing
      const all: Line[] = []; const seen = new Set<string>()
      for (let i = 0; i < blobs.length; i++) {
        setProgress(blobs.length > 1 ? `Reading page ${i + 1} of ${blobs.length}…` : 'Reading your paper…')
        try {
          const d = await api<Draft>('/inventory/photo-import', { method: 'POST', body: JSON.stringify({ mediaType: 'image/jpeg', imageBase64: await toBase64(blobs[i].blob) }) })
          for (const l of d.lines ?? []) {
            const c = classify(l.name, l.unit, !!l.check, existing, unitList, seen)
            all.push({ key: `${i}-${all.length}`, name: l.name, quantity: String(l.quantity), unit: l.unit, price: l.unitPrice == null ? '' : String(l.unitPrice), check: !!l.check || !unitList.some((u) => u.code === l.unit), ...c })
          }
        } catch (e) { problems.push(`Page ${i + 1}: ${msg(e)}`); if (e instanceof ApiError && (e.status === 429 || e.status === 503)) break }
      }
      if (all.length === 0) { setErr(problems[0] ?? 'We could not find any stock lines on that paper. Try a clearer, closer photo.'); return }
      if (problems.length > 0) setErr(problems.join(' '))
      setLines(all)
    } catch (e) { setErr(msg(e)) } finally { setBusy(false); setProgress('') }
  }

  const upd = (key: string, patch: Partial<Line>) => setLines((ls) => ls && ls.map((l) => l.key === key ? { ...l, ...patch } : l))
  /** Changing the name or unit re-checks the line against the stock you have, so a unit that does not fit is caught before saving. */
  const edit = (key: string, patch: Partial<Line>) => setLines((ls) => {
    if (!ls) return ls
    const seen = new Set<string>(); const out: Line[] = []
    for (const l of ls) {
      if (l.key !== key) { if (l.kind !== 'skip') seen.add(norm(l.name)); out.push(l); continue }
      const m = { ...l, ...patch }; const c = classify(m.name, m.unit, false, items.current, units, seen); if (c.kind !== 'skip') seen.add(norm(m.name))
      out.push({ ...m, ...c, keep: c.keep, check: false })
    }
    return out
  })
  const picked = (lines ?? []).filter((l) => l.keep && l.kind !== 'skip')
  const bad = picked.filter((l) => !valid(l, units)).length
  const news = picked.filter((l) => l.kind === 'new').length; const adds = picked.filter((l) => l.kind === 'add').length
  const label = picked.length === 0 ? 'Tick the lines to add' : news && adds ? `Add ${news} new item${news === 1 ? '' : 's'} and add stock to ${adds}` : news ? `Add ${news} new item${news === 1 ? '' : 's'} with stock` : `Add stock to ${adds} item${adds === 1 ? '' : 's'}`

  async function save() {
    setBusy(true); setErr(null); setOk(null)
    let made = 0, topped = 0; const failed: string[] = []; const done = new Set<string>()
    try {
      for (const l of picked) {
        const u = units.find((x) => x.code === l.unit)!; const price = l.price.trim() === '' ? 0 : num(l.price)
        try {
          if (l.kind === 'new') {
            const pack = u.family === 'PACK'
            const item = await api<{ id: string }>('/inventory/items', { method: 'POST', body: JSON.stringify({ name: l.name.trim().slice(0, 80), itemKind: 'RAW', baseUnit: pack ? 'pcs' : u.baseCode, purchaseUnit: u.code, ...(pack ? { purchaseToBase: 1 } : {}) }) })
            await api('/inventory/opening', { method: 'POST', body: JSON.stringify({ outletId, stockItemId: item.id, quantity: l.quantity.trim(), unit: u.code, unitPrice: price }) })
            made++
          } else if (l.existing) {
            const it = l.existing
            let opened = false
            if (num(it.onHand) === 0 && !it.avgCostKnown) {
              try { await api('/inventory/opening', { method: 'POST', body: JSON.stringify({ outletId, stockItemId: it.id, quantity: l.quantity.trim(), unit: u.code, unitPrice: price }) }); opened = true } catch (e) { if (!(e instanceof ApiError && e.code === 'OPENING_ALREADY_SET')) throw e }
            }
            if (!opened) await api('/inventory/adjustments', { method: 'POST', body: JSON.stringify({ outletId, stockItemId: it.id, quantity: l.quantity.trim(), unit: u.code, reasonCode: 'FOUND_STOCK', note: 'Added from a stock paper' }) })
            topped++
          }
          done.add(l.key)
        } catch (e) { failed.push(`${l.name} (${msg(e)})`) }
      }
    } finally {
      setBusy(false)
      onDone()
      const parts = [made ? `Added ${made} new item${made === 1 ? '' : 's'}` : '', topped ? `added stock to ${topped} item${topped === 1 ? '' : 's'}` : ''].filter(Boolean)
      if (parts.length) { const t = parts.join(', '); setOk(t.charAt(0).toUpperCase() + t.slice(1) + '.') }
      if (failed.length) setErr(`These were not saved: ${failed.join('; ')}.`)
      setLines((ls) => { const rest = (ls ?? []).filter((l) => !done.has(l.key)); return rest.length > 0 && failed.length > 0 ? rest : null })
      if (failed.length === 0) forget()
    }
  }

  return (
    <section className="card stack" aria-label="Photo to stock">
      <div><p className="muted" style={{ margin: 0, fontWeight: 700, fontSize: '.75rem' }}>AI HELPER</p><h3 style={{ margin: 0 }}>Photo to stock</h3></div>
      <p className="muted">Choose a stock list or a purchase bill as photos (one or several pages, or take them with your phone camera) or as a PDF. Galla copies the items, quantities and prices exactly as written, and never guesses a missing quantity or price. A new name becomes a new stock item. A name you already have gets the quantity added to its stock. You check every line before anything changes.</p>
      {available === false && <p role="status" className="muted">The AI helper is not switched on for this server yet, so this cannot read papers. You can still add stock by hand or import a spreadsheet below.</p>}
      {err && <p role="alert" className="alert">{err}</p>}{ok && <p role="status" className="ok">{ok}</p>}
      <label>Stock paper (pictures or PDF)<input type="file" accept="image/*,application/pdf,.pdf" multiple disabled={busy || available === false} onChange={(e) => { const f = Array.from(e.target.files ?? []); e.target.value = ''; void pick(f) }} /></label>
      {busy && !lines && <p role="status" className="muted">{progress || 'Reading your paper…'} This can take up to a minute.</p>}
      {pages.length > 0 && <div className="row wrap" aria-label="Pages being read">{pages.map((u, i) => <img key={u} src={u} alt={`Page ${i + 1}`} style={{ height: 72, borderRadius: 8, border: '1px solid #eadbd0' }} />)}</div>}
      {lines && (<>
        <p className="muted">Check the names, quantities and units. Lines marked <b>Check</b> were hard to read. Prices are per unit; if the paper showed none, the cost stays ₹0 until you record a purchase. Items you already have only get stock added, nothing else changes. For purchases with a supplier and bill, use the Buying tab.</p>
        <div style={{ overflowX: 'auto' }}><table className="table"><thead><tr><th>Add</th><th>Item</th><th>Quantity</th><th>Unit</th><th>Price per unit (₹)</th></tr></thead>
          <tbody>{lines.map((l) => <tr key={l.key}>
            <td><input type="checkbox" checked={l.keep && l.kind !== 'skip'} disabled={l.kind === 'skip'} onChange={(e) => upd(l.key, { keep: e.target.checked })} aria-label={`Add ${l.name}`} />{(l.check || l.note) && <div className="muted" style={{ fontSize: '.75rem', fontWeight: 700 }}>{l.note || 'Check'}</div>}</td>
            <td><input value={l.name} disabled={l.kind === 'skip'} onChange={(e) => edit(l.key, { name: e.target.value })} aria-label={`Name of ${l.name}`} />{l.kind === 'add' && l.existing && <div className="muted" style={{ fontSize: '.75rem' }}>have {+Number(l.existing.onHand).toFixed(3)} {l.existing.baseUnit}</div>}</td>
            <td><input value={l.quantity} inputMode="decimal" onChange={(e) => upd(l.key, { quantity: e.target.value })} aria-label={`Quantity of ${l.name}`} aria-invalid={l.keep && !validQty(l)} /></td>
            <td><select value={l.unit} disabled={l.kind === 'skip'} onChange={(e) => edit(l.key, { unit: e.target.value })} aria-label={`Unit of ${l.name}`}><option value="">Choose…</option>{units.map((u) => <option key={u.code} value={u.code}>{u.code}</option>)}</select></td>
            <td><input value={l.price} inputMode="decimal" onChange={(e) => upd(l.key, { price: e.target.value })} aria-label={`Price of ${l.name}`} aria-invalid={l.keep && !validPrice(l)} placeholder="none" /></td>
          </tr>)}</tbody></table></div>
        {bad > 0 && <p role="alert" className="alert">{bad} {bad === 1 ? 'line has' : 'lines have'} a missing name, unit or quantity, or a price that is not a number. Fix or untick {bad === 1 ? 'it' : 'them'}.</p>}
        <div className="row"><button className="btn primary" disabled={busy || bad > 0 || picked.length === 0} onClick={() => void save()}>{label}</button>
          <button className="btn" disabled={busy} onClick={() => { setLines(null); forget() }}>Discard</button></div></>)}
    </section>)
}
