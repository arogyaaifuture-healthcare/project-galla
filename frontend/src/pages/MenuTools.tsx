import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'

type Item = { id: string; name: string; basePrice: string }
type PosItem = { id: string; taxProfileId: string | null; stationId: string | null; variants: { id: string; name: string; price: string }[]; groupIds: string[] }
type Group = { id: string; name: string; minSelect: number; maxSelect: number; modifiers: { id: string; name: string; price: string }[] }
type Named = { id: string; name: string; active: boolean }
type ImportResult = { dryRun: boolean; rows: number; created: number; errors: { row: number; message: string }[] }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** Menu extras: tax and station per item, sizes (variants), modifier groups and bulk CSV import. */
export default function MenuTools() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [items, setItems] = useState<Item[]>([]); const [pos, setPos] = useState<Record<string, PosItem>>({})
  const [tax, setTax] = useState<Named[]>([]); const [stations, setStations] = useState<Named[]>([]); const [groups, setGroups] = useState<Group[]>([])
  const [csv, setCsv] = useState(''); const [result, setResult] = useState<ImportResult | null>(null)
  const [error, setError] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null)

  const load = useCallback(async (o: string) => {
    try {
      const [it, cat, t, s, g] = await Promise.all([api<Item[]>('/menu/items?outletId=' + o), api<{ items: PosItem[]; groups: Group[] }>('/catalog/pos?outletId=' + o), api<Named[]>('/tax-profiles'), api<Named[]>('/stations?outletId=' + o), api<Group[]>('/modifier-groups?outletId=' + o)])
      setItems(it); setPos(Object.fromEntries(cat.items.map((p) => [p.id, p]))); setTax(t.filter((x) => x.active)); setStations(s.filter((x) => x.active)); setGroups(g)
    } catch (e) { setError(msg(e)) }
  }, [])
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) { setOutlet(l[0].id); return load(l[0].id) } }).catch((e) => setError(msg(e))) }, [load])

  const run = async (fn: () => Promise<unknown>, ok: string) => { setError(null); setNote(null); try { await fn(); setNote(ok); if (outlet) await load(outlet) } catch (e) { setError(msg(e)) } }
  const assign = (id: string, taxProfileId: string | null, stationId: string | null) => {
    setPos((m) => ({ ...m, [id]: { ...(m[id] ?? { variants: [], groupIds: [] }), id, taxProfileId, stationId } }))      // show the choice at once, so a quick second change never starts from stale values
    return run(() => api(`/menu/items/${id}/assignment`, { method: 'PUT', body: JSON.stringify({ taxProfileId, stationId }) }), 'Saved.')
  }
  const addVariant = (id: string) => { const name = window.prompt('Size name (for example Half)'); if (!name) return; const price = window.prompt('Price for ' + name); if (!price) return; void run(() => api(`/menu/items/${id}/variants`, { method: 'POST', body: JSON.stringify({ name, price }) }), 'Size added.') }
  const attach = (id: string, ids: string[]) => run(() => api(`/menu/items/${id}/modifier-groups`, { method: 'PUT', body: JSON.stringify({ groupIds: ids }) }), 'Saved.')
  async function doImport(dry: boolean) {
    if (!outlet) return; setError(null); setNote(null)
    try { const r = await api<ImportResult>('/menu/import?outletId=' + outlet, { method: 'POST', body: JSON.stringify({ csv, dryRun: dry }) }); setResult(r); if (!dry && r.errors.length === 0) { setNote(`Imported ${r.created} items.`); setCsv(''); await load(outlet) } } catch (e) { setError(msg(e)) }
  }
  async function addGroup(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (!outlet) return; const f = new FormData(e.currentTarget); const form = e.currentTarget
    await run(async () => { await api('/modifier-groups', { method: 'POST', body: JSON.stringify({ outletId: outlet, name: f.get('name'), minSelect: Number(f.get('min')), maxSelect: Number(f.get('max')) }) }); form.reset() }, 'Group added.')
  }
  const addModifier = (g: Group) => { const name = window.prompt('Option name for ' + g.name + ' (for example Extra cheese)'); if (!name) return; const price = window.prompt('Extra price (0 for free)', '0'); void run(() => api(`/modifier-groups/${g.id}/modifiers`, { method: 'POST', body: JSON.stringify({ name, price: price || '0' }) }), 'Option added.') }

  return (
    <div className="stack">
      {error && <div role="alert" className="alert">{error}</div>}{note && <div role="status" className="ok">{note}</div>}
      <section className="panel stack" aria-label="Item settings"><h2>Tax, station and sizes per item</h2>
        {items.length === 0 ? <p className="muted">Add menu items first.</p> : (
          <table className="tbl"><thead><tr><th>Item</th><th>Tax</th><th>Kitchen station</th><th>Sizes</th><th>Options</th></tr></thead><tbody>{items.map((i) => { const p = pos[i.id]; return (
            <tr key={i.id}><td>{i.name}</td>
              <td><select aria-label={'Tax for ' + i.name} value={p?.taxProfileId ?? ''} onChange={(e) => assign(i.id, e.target.value || null, p?.stationId ?? null)}><option value="">No tax</option>{tax.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}</select></td>
              <td><select aria-label={'Station for ' + i.name} value={p?.stationId ?? ''} onChange={(e) => assign(i.id, p?.taxProfileId ?? null, e.target.value || null)}><option value="">None</option>{stations.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</select></td>
              <td>{p?.variants.map((v) => `${v.name} ₹${v.price}`).join(', ') || '—'} <button className="btn small" onClick={() => addVariant(i.id)}>Add size</button></td>
              <td>{groups.length === 0 ? '—' : <select aria-label={'Option groups for ' + i.name} multiple value={p?.groupIds ?? []} onChange={(e) => attach(i.id, [...e.target.selectedOptions].map((o) => o.value))}>{groups.map((g) => <option key={g.id} value={g.id}>{g.name}</option>)}</select>}</td></tr>) })}</tbody></table>)}
      </section>
      <section className="panel stack" aria-label="Option groups"><h2>Option groups (modifiers)</h2>
        <ul className="plain">{groups.map((g) => <li key={g.id} className="row wrap"><strong>{g.name}</strong> choose {g.minSelect}–{g.maxSelect}: {g.modifiers.map((m) => `${m.name}${Number(m.price) > 0 ? ' +₹' + m.price : ''}`).join(', ') || 'no options'}<button className="btn small" onClick={() => addModifier(g)}>Add option</button></li>)}</ul>
        <form className="row wrap" aria-label="Add option group" onSubmit={addGroup}><label>Group name<input name="name" required maxLength={60} placeholder="Toppings" /></label><label>Choose at least<input name="min" type="number" min={0} max={20} defaultValue={0} /></label><label>At most<input name="max" type="number" min={1} max={20} defaultValue={1} /></label><button className="btn primary">Add group</button></form>
      </section>
      <section className="panel stack" aria-label="Import menu"><h2>Import menu from a spreadsheet</h2>
        <p className="muted">Save your sheet as CSV with the columns <code>category, name, price</code> and optionally <code>food_type, short_code, tax_profile, station</code>. Nothing is imported unless every row is correct.</p>
        <label>CSV file<input type="file" accept=".csv,text/csv" onChange={async (e) => { const f = e.target.files?.[0]; if (f) setCsv(await f.text()) }} /></label>
        <label>…or paste it here<textarea rows={6} value={csv} onChange={(e) => setCsv(e.target.value)} /></label>
        <div className="row"><button className="btn" disabled={!csv.trim()} onClick={() => doImport(true)}>Check only</button><button className="btn primary" disabled={!csv.trim()} onClick={() => doImport(false)}>Import</button></div>
        {result && (result.errors.length === 0 ? <p role="status" className="ok">{result.dryRun ? `All ${result.rows} rows look good.` : `Imported ${result.created} items.`}</p> : <div role="alert" className="alert"><strong>Nothing was imported. Fix these rows:</strong><ul>{result.errors.map((x, i) => <li key={i}>Row {x.row}: {x.message}</li>)}</ul></div>)}
      </section>
    </div>
  )
}
