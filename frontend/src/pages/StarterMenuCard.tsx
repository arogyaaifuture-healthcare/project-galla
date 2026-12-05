import { useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'

type Template = { key: string; title: string; description: string; note: string; categories: number; items: number; categoryNames: string[] }
type Result = { key: string; categoriesCreated: number; itemsCreated: number; itemsSkipped: number }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** Ready-made menus. The owner picks the one that matches the business; the items arrive as ordinary items that can be renamed, repriced, switched off or added to. */
export default function StarterMenuCard({ outletId, hasItems, onApplied }: { outletId: string; hasItems: boolean; onApplied: () => void }) {
  const [list, setList] = useState<Template[]>([]); const [busy, setBusy] = useState<string | null>(null)
  const [note, setNote] = useState<string | null>(null); const [error, setError] = useState<string | null>(null)
  useEffect(() => { api<Template[]>('/starter-menus').then(setList).catch((e) => setError(msg(e))) }, [])

  async function apply(t: Template) {
    setBusy(t.key); setError(null); setNote(null)
    try {
      const r = await api<Result>(`/starter-menus/${t.key}/apply?outletId=${outletId}`, { method: 'POST', body: '{}' })
      setNote(r.itemsCreated === 0 ? `Nothing new to add: all ${r.itemsSkipped} items from this menu are already there.`
        : `Added ${r.itemsCreated} items${r.itemsSkipped ? `. ${r.itemsSkipped} that were already on your menu were left as they are` : ''}. Check the prices, then set tax and kitchen station on the items.`)
      onApplied()
    } catch (e) { setError(msg(e)) } finally { setBusy(null) }
  }
  if (list.length === 0 && !error) return null
  const body = (
    <div className="stack">
      <p className="muted">{hasItems ? 'Add a ready-made menu to the one you have. Items you already have are never changed.' : 'Your menu is empty. Start with the ready-made menu that matches your business, then change any name or price, or add your own.'}</p>
      {error && <div role="alert" className="alert">{error}</div>}{note && <div role="status" className="ok">{note}</div>}
      <div className="row wrap">{list.map((t) => (
        <section key={t.key} className="panel stack" aria-label={t.title}>
          <h3>{t.title}</h3><p>{t.description}</p>
          <p className="muted">{t.items} items in {t.categories} categories: {t.categoryNames.join(', ')}.</p>
          <p className="muted">{t.note}</p>
          <button className="btn primary" disabled={busy !== null} onClick={() => void apply(t)}>{busy === t.key ? 'Adding…' : `Add the ${t.title} menu`}</button>
        </section>))}</div>
    </div>)
  return hasItems
    ? <details className="panel"><summary>Add a ready-made menu</summary>{body}</details>
    : <section className="panel stack" aria-label="Ready-made menus"><h3>Start with a ready-made menu</h3>{body}</section>
}
