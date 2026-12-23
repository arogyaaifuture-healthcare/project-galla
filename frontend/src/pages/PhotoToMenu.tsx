import { useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { shrinkToJpeg } from '../lib/resizeImage'

type Draft = { categories: { name: string; items: { name: string; price: string | number; foodType: string | null }[] }[]; itemCount: number }
type Line = { key: string; category: string; name: string; price: string; foodType: string; keep: boolean }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const toBase64 = (b: Blob) => new Promise<string>((res, rej) => { const r = new FileReader(); r.onload = () => res(String(r.result).split(',')[1] ?? ''); r.onerror = () => rej(new Error('read')); r.readAsDataURL(b) })

/** Menu tools → Photo to menu: the AI reads a picture of a printed menu into a draft. The owner reviews every line; nothing is saved until Import. */
export default function PhotoToMenu({ outletId, onDone }: { outletId: string; onDone: () => void }) {
  const [available, setAvailable] = useState<boolean | null>(null); const [lines, setLines] = useState<Line[] | null>(null)
  const [busy, setBusy] = useState(false); const [err, setErr] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null)
  useEffect(() => { api<{ available: boolean }>('/menu/photo-import/status').then((s) => setAvailable(s.available)).catch(() => setAvailable(false)) }, [])

  async function pick(file: File | undefined) {
    if (!file) return
    setBusy(true); setErr(null); setOk(null); setLines(null)
    try {
      const jpeg = await shrinkToJpeg(file, 1600, 0.85)
      const d = await api<Draft>('/menu/photo-import', { method: 'POST', body: JSON.stringify({ mediaType: 'image/jpeg', imageBase64: await toBase64(jpeg) }) })
      if (d.itemCount === 0) setErr('We could not find any dishes in that picture. Try a clearer, closer photo of one page.')
      else setLines(d.categories.flatMap((c, ci) => c.items.map((i, ii) => ({ key: `${ci}-${ii}`, category: c.name, name: i.name, price: String(i.price), foodType: i.foodType ?? 'NA', keep: true }))))
    } catch (e) { setErr(e instanceof ApiError ? e.message : 'That picture could not be used. Please try another one.') } finally { setBusy(false) }
  }
  const upd = (key: string, p: Partial<Line>) => setLines((ls) => ls && ls.map((l) => (l.key === key ? { ...l, ...p } : l)))
  const valid = (l: Line) => l.name.trim().length > 0 && /^\d{1,8}(\.\d{1,2})?$/.test(l.price.trim())
  const chosen = (lines ?? []).filter((l) => l.keep)
  const bad = chosen.filter((l) => !valid(l)).length

  async function save() {
    if (!lines || bad > 0) return
    setBusy(true); setErr(null); let made = 0
    try {
      const existing = await api<{ id: string; name: string }[]>(`/menu/categories?outletId=${outletId}`)
      const ids = new Map(existing.map((c) => [c.name.toLowerCase(), c.id]))
      for (const l of chosen) {
        let cid = ids.get(l.category.toLowerCase())
        if (!cid) { const c = await api<{ id: string }>('/menu/categories', { method: 'POST', body: JSON.stringify({ outletId, name: l.category.slice(0, 80) }) }); cid = c.id; ids.set(l.category.toLowerCase(), cid) }
        await api('/menu/items', { method: 'POST', body: JSON.stringify({ outletId, categoryId: cid, name: l.name.trim(), basePrice: l.price.trim(), foodType: l.foodType }) })
        made++
        setLines((ls) => ls && ls.filter((x) => x.key !== l.key))
      }
      setLines(null); setOk(`Added ${made} ${made === 1 ? 'item' : 'items'} to your menu.`); onDone()
    } catch (e) { setErr(`${msg(e)} ${made > 0 ? `${made} were added before this stopped; the rest are still listed below.` : ''}`.trim()); if (made > 0) onDone() } finally { setBusy(false) }
  }

  return (
    <section className="menu-tools-card" aria-label="Photo to menu">
      <div className="menu-tools-card-heading"><div><p className="menu-tools-eyebrow">AI HELPER</p><h3>Photo to menu</h3></div></div>
      <p className="muted">Take or choose a clear photo of one page of your printed menu. Galla drafts the items and prices. You check every line before anything is added.</p>
      {available === false && <p role="status" className="muted">The AI helper is not switched on for this server yet, so this cannot read photos. You can still add items by hand or import a spreadsheet below.</p>}
      {err && <p role="alert" className="alert">{err}</p>}{ok && <p role="status" className="ok">{ok}</p>}
      {available && <label>Menu photo<input type="file" accept="image/*" capture="environment" disabled={busy} onChange={(e) => { void pick(e.target.files?.[0]); e.target.value = '' }} /></label>}
      {busy && !lines && <p role="status" className="muted">Reading your menu… this can take up to a minute.</p>}
      {lines && lines.length > 0 && <>
        <p className="muted">Check the names and prices. Untick anything you do not want. Prices are the ones printed on the menu, before any tax.</p>
        <div style={{ overflowX: 'auto' }}><table className="table"><thead><tr><th>Add</th><th>Section</th><th>Dish</th><th>Price (₹)</th><th>Type</th></tr></thead>
          <tbody>{lines.map((l) => <tr key={l.key}>
            <td><input type="checkbox" checked={l.keep} onChange={(e) => upd(l.key, { keep: e.target.checked })} aria-label={`Add ${l.name}`} /></td>
            <td><input value={l.category} maxLength={80} onChange={(e) => upd(l.key, { category: e.target.value })} aria-label={`Section for ${l.name}`} /></td>
            <td><input value={l.name} maxLength={120} onChange={(e) => upd(l.key, { name: e.target.value })} aria-label={`Name of ${l.name}`} /></td>
            <td><input value={l.price} inputMode="decimal" onChange={(e) => upd(l.key, { price: e.target.value })} aria-label={`Price of ${l.name}`} aria-invalid={l.keep && !valid(l)} /></td>
            <td><select value={l.foodType} onChange={(e) => upd(l.key, { foodType: e.target.value })} aria-label={`Type of ${l.name}`}><option value="VEG">Veg</option><option value="NON_VEG">Non-veg</option><option value="EGG">Egg</option><option value="NA">Not set</option></select></td></tr>)}</tbody></table></div>
        {bad > 0 && <p role="alert" className="alert">{bad} {bad === 1 ? 'line has' : 'lines have'} a missing name or a price that is not a number. Fix or untick {bad === 1 ? 'it' : 'them'}.</p>}
        <div className="row"><button className="btn primary" disabled={busy || bad > 0 || chosen.length === 0} onClick={() => void save()}>Add {chosen.length} {chosen.length === 1 ? 'item' : 'items'} to menu</button>
          <button className="btn" disabled={busy} onClick={() => setLines(null)}>Discard</button></div></>}
    </section>)
}
