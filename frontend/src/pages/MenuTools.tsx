import { useCallback, useEffect, useMemo, useState } from 'react'
import PhotoToMenu from './PhotoToMenu'
import { api, ApiError } from '../lib/api'
import Pagination from '../components/Pagination'
import ComboEditor from './ComboEditor'

type Item = { id: string; name: string; basePrice: string; shortCode: string | null; foodType: string }
type PosItem = { id: string; taxProfileId: string | null; stationId: string | null; variants: { id: string; name: string; price: string }[]; groupIds: string[]; soldRecently?: number; itemKind?: string; packagingCharge?: string; barcode?: string | null }
type Group = { id: string; name: string; minSelect: number; maxSelect: number; modifiers: { id: string; name: string; price: string }[] }
type Named = { id: string; name: string; active: boolean }
type ImportResult = { dryRun: boolean; rows: number; created: number; errors: { row: number; message: string }[] }
type ItemFilter = 'all' | 'popular' | 'VEG' | 'NON_VEG' | 'EGG'
const ITEM_PAGE_SIZE = 5
const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** Menu extras: tax and station per item, sizes (variants), modifier groups and bulk CSV import. */
export default function MenuTools() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [items, setItems] = useState<Item[]>([])
  const [pos, setPos] = useState<Record<string, PosItem>>({})
  const [tax, setTax] = useState<Named[]>([])
  const [stations, setStations] = useState<Named[]>([])
  const [groups, setGroups] = useState<Group[]>([])
  const [csv, setCsv] = useState('')
  const [result, setResult] = useState<ImportResult | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [note, setNote] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  const [query, setQuery] = useState('')
  const [filter, setFilter] = useState<ItemFilter>('all')
  const [page, setPage] = useState(1)
  const [comboFor, setComboFor] = useState<string | null>(null)

  const filteredItems = useMemo(() => {
    const search = query.trim().toLowerCase()
    const filtered = items.filter((item) =>
      (filter === 'all' || filter === 'popular' || item.foodType === filter) &&
      (!search || item.name.toLowerCase().includes(search) || (item.shortCode ?? '').toLowerCase().includes(search)))
    if (filter === 'popular') {
      filtered.sort((a, b) => (pos[b.id]?.soldRecently ?? -1) - (pos[a.id]?.soldRecently ?? -1))
    }
    return filtered
  }, [items, pos, query, filter])
  const currentPage = Math.min(page, Math.max(1, Math.ceil(filteredItems.length / ITEM_PAGE_SIZE)))
  const visibleItems = filteredItems.slice((currentPage - 1) * ITEM_PAGE_SIZE, currentPage * ITEM_PAGE_SIZE)

  const load = useCallback(async (o: string) => {
    setLoading(true)
    try {
      const [it, cat, t, s, g] = await Promise.all([
        api<Item[]>('/menu/items?outletId=' + o),
        api<{ items: PosItem[]; groups: Group[] }>('/catalog/pos?outletId=' + o),
        api<Named[]>('/tax-profiles'),
        api<Named[]>('/stations?outletId=' + o),
        api<Group[]>('/modifier-groups?outletId=' + o),
      ])
      setItems(it)
      setPos(Object.fromEntries(cat.items.map((p) => [p.id, p])))
      setTax(t.filter((x) => x.active))
      setStations(s.filter((x) => x.active))
      setGroups(g)
    } catch (e) {
      setError(msg(e))
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    api<{ id: string }[]>('/outlets')
      .then((l) => {
        if (!l[0]) {
          setError('No outlet found for this restaurant.')
          setLoading(false)
          return
        }
        setOutlet(l[0].id)
        return load(l[0].id)
      })
      .catch((e) => {
        setError(msg(e))
        setLoading(false)
      })
  }, [load])

  const run = async (fn: () => Promise<unknown>, ok: string) => {
    setError(null)
    setNote(null)
    try {
      await fn()
      setNote(ok)
      if (outlet) await load(outlet)
    } catch (e) {
      setError(msg(e))
    }
  }

  const assign = (id: string, taxProfileId: string | null, stationId: string | null) => {
    setPos((m) => ({ ...m, [id]: { ...(m[id] ?? { variants: [], groupIds: [] }), id, taxProfileId, stationId } }))
    return run(() => api(`/menu/items/${id}/assignment`, { method: 'PUT', body: JSON.stringify({ taxProfileId, stationId }) }), 'Saved.')
  }

  const addVariant = (id: string) => {
    const name = window.prompt('Size name (for example Half)')
    if (!name) return
    const price = window.prompt('Price for ' + name)
    if (!price) return
    void run(() => api(`/menu/items/${id}/variants`, { method: 'POST', body: JSON.stringify({ name, price }) }), 'Size added.')
  }

  const attach = (id: string, ids: string[]) =>
    run(() => api(`/menu/items/${id}/modifier-groups`, { method: 'PUT', body: JSON.stringify({ groupIds: ids }) }), 'Saved.')

  async function doImport(dry: boolean) {
    if (!outlet) return
    setError(null)
    setNote(null)
    try {
      const r = await api<ImportResult>('/menu/import?outletId=' + outlet, { method: 'POST', body: JSON.stringify({ csv, dryRun: dry }) })
      setResult(r)
      if (!dry && r.errors.length === 0) {
        setNote(`Imported ${r.created} items.`)
        setCsv('')
        await load(outlet)
      }
    } catch (e) {
      setError(msg(e))
    }
  }

  async function addGroup(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault()
    if (!outlet) return
    const f = new FormData(e.currentTarget)
    const form = e.currentTarget
    await run(async () => {
      await api('/modifier-groups', { method: 'POST', body: JSON.stringify({ outletId: outlet, name: f.get('name'), minSelect: Number(f.get('min')), maxSelect: Number(f.get('max')) }) })
      form.reset()
    }, 'Group added.')
  }

  const addModifier = (g: Group) => {
    const name = window.prompt('Option name for ' + g.name + ' (for example Extra cheese)')
    if (!name) return
    const price = window.prompt('Extra price (0 for free)', '0')
    void run(() => api(`/modifier-groups/${g.id}/modifiers`, { method: 'POST', body: JSON.stringify({ name, price: price || '0' }) }), 'Option added.')
  }

  return (
    <div className="menu-tools">
      <header className="menu-tools-heading">
        <div className="menu-tools-title">
          <span className="menu-tools-mark" aria-hidden="true">🛠️</span>
          <div>
            <p className="menu-tools-eyebrow">MENU CONFIGURATION</p>
            <h2>Menu tools</h2>
            <p>Configure tax, prep stations, sizes and add-ons.</p>
          </div>
        </div>
        <div className="menu-tools-stats" aria-label="Menu tools overview">
          <article><span>Menu items</span><strong>{loading ? '…' : items.length}</strong></article>
          <article><span>Active tax profiles</span><strong>{loading ? '…' : tax.length}</strong></article>
          <article><span>Active stations</span><strong>{loading ? '…' : stations.length}</strong></article>
          <article><span>Option groups</span><strong>{loading ? '…' : groups.length}</strong></article>
        </div>
      </header>

      {(error || note) && (
        <div className="menu-tools-feedback">
          {error && <div role="alert" className="alert">{error}</div>}
          {note && <div role="status" className="ok">{note}</div>}
        </div>
      )}

      <div className="menu-tools-workspace">
        <section className="menu-tools-card menu-tools-items" aria-label="Item settings">
          <div className="menu-tools-card-heading">
            <div>
              <p className="menu-tools-eyebrow">ITEM CONFIGURATION</p>
              <h3>Tax, station and sizes per item</h3>
            </div>
            <span className="menu-tools-count">{loading ? 'Loading' : `${items.length} items`}</span>
          </div>
          <p className="menu-tools-helper">Assign tax and kitchen stations, add size variants and connect option groups.</p>
          <div className="menu-tools-filters">
            <label className="menu-tools-search">
              <span className="sr-only">Search item settings</span>
              <span aria-hidden="true">⌕</span>
              <input type="search" placeholder="Search items or code" value={query} onChange={(e) => { setQuery(e.target.value); setPage(1) }} />
            </label>
            <div className="menu-tools-filter-chips" role="group" aria-label="Filter item settings">
              {([
                ['all', 'All', ''],
                ['popular', 'Popular', '★'],
                ['VEG', 'Veg', '🌿'],
                ['NON_VEG', 'Non-Veg', '🍗'],
                ['EGG', 'Egg', '🥚'],
              ] as const).map(([value, label, icon]) => (
                <button key={value} type="button" className={filter === value ? 'on' : ''} aria-pressed={filter === value} onClick={() => { setFilter(value); setPage(1) }}>
                  {icon && <span aria-hidden="true">{icon}</span>}{label}
                </button>
              ))}
            </div>
          </div>
          <div className="menu-tools-results">
          {filter === 'popular' && <p className="menu-tools-popular-note">Sorted by orders in the last 30 days; items without order data appear last.</p>}
          {items.length === 0 ? (
            <div className="menu-tools-empty" role={loading ? 'status' : undefined}>
              <span aria-hidden="true">{loading ? '⌛' : '🍽️'}</span>
              <strong>{loading ? 'Loading menu settings' : 'No menu items yet'}</strong>
              <p>{loading ? 'Your item settings will appear here shortly.' : 'Add menu items in Menu to configure them here.'}</p>
            </div>
          ) : filteredItems.length === 0 ? (
            <div className="menu-tools-empty">
              <strong>No matching items</strong>
              <p>Try a different search or filter.</p>
            </div>
          ) : (
            <>
            <div className="menu-tools-table-wrap" role="region" aria-label="Item assignment table" tabIndex={0}>
              <table className="tbl menu-tools-table">
                <thead>
                  <tr><th>Item</th><th>Tax</th><th>Kitchen station</th><th>Sizes</th><th>Options</th><th>Packaging ₹</th><th>Barcode</th><th>Combo</th></tr>
                </thead>
                <tbody>
                  {visibleItems.map((i) => {
                    const p = pos[i.id]
                    return (
                      <tr key={i.id}>
                        <td className="menu-tools-item-name">{i.name}</td>
                        <td>
                          <select aria-label={'Tax for ' + i.name} value={p?.taxProfileId ?? ''} onChange={(e) => assign(i.id, e.target.value || null, p?.stationId ?? null)}>
                            <option value="">No tax</option>
                            {tax.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
                          </select>
                        </td>
                        <td>
                          <select aria-label={'Station for ' + i.name} value={p?.stationId ?? ''} onChange={(e) => assign(i.id, p?.taxProfileId ?? null, e.target.value || null)}>
                            <option value="">None</option>
                            {stations.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
                          </select>
                        </td>
                        <td>
                          <div className="menu-tools-sizes">
                            <span>{p?.variants.map((v) => `${v.name} ₹${v.price}`).join(', ') || '—'}</span>
                            <button className="btn small" onClick={() => addVariant(i.id)}>Add size</button>
                          </div>
                        </td>
                        <td>
                          {groups.length === 0 ? '—' : (
                            <select
                              className="menu-tools-group-select"
                              aria-label={'Option groups for ' + i.name}
                              multiple
                              value={p?.groupIds ?? []}
                              onChange={(e) => attach(i.id, [...e.target.selectedOptions].map((o) => o.value))}
                            >
                              {groups.map((g) => <option key={g.id} value={g.id}>{g.name}</option>)}
                            </select>
                          )}
                        </td>
                        <td>
                          <input className="menu-tools-pack" aria-label={'Packaging charge for ' + i.name} inputMode="decimal" size={6} defaultValue={p?.packagingCharge && Number(p.packagingCharge) > 0 ? p.packagingCharge : ''} placeholder="0.00"
                            onBlur={(e) => { const v = e.target.value.trim() || '0'; if (/^\d{1,8}(\.\d{1,2})?$/.test(v) && Number(v) !== Number(p?.packagingCharge ?? 0)) void run(() => api(`/menu/items/${i.id}/packaging`, { method: 'PUT', body: JSON.stringify({ packagingCharge: v }) }), 'Saved.') }} />
                        </td>
                        <td>
                          <input className="menu-tools-pack" aria-label={'Barcode for ' + i.name} size={12} maxLength={32} defaultValue={p?.barcode ?? ''} placeholder="Scan or type"
                            onKeyDown={(e) => { if (e.key === 'Enter') e.currentTarget.blur() }}
                            onBlur={(e) => { const v = e.target.value.trim(); if (v !== (p?.barcode ?? '')) void run(() => api(`/menu/items/${i.id}/barcode`, { method: 'PUT', body: JSON.stringify({ barcode: v }) }), v ? 'Barcode saved.' : 'Barcode removed.') }} />
                        </td>
                        <td><button className="btn small" aria-label={'Combo settings for ' + i.name} onClick={() => setComboFor(i.id)}>{p?.itemKind === 'COMBO' ? 'Edit combo' : 'Make combo'}</button></td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
            <Pagination page={currentPage} pageSize={ITEM_PAGE_SIZE} totalItems={filteredItems.length} label="Item settings" onPageChange={setPage} />
            </>
          )}
          </div>
        </section>

        <div className="menu-tools-side">
          <section className="menu-tools-card menu-tools-groups" aria-label="Option groups">
            <div className="menu-tools-card-heading">
              <div>
                <p className="menu-tools-eyebrow">ITEM ADD-ONS</p>
                <h3>Option groups</h3>
              </div>
              <span className="menu-tools-count">{loading ? 'Loading' : `${groups.length} groups`}</span>
            </div>
            {groups.length === 0 ? (
              <p className="menu-tools-empty-inline">{loading ? 'Loading option groups…' : 'Create a group below to add choices or extras to menu items.'}</p>
            ) : (
              <ul className="menu-tools-group-list">
                {groups.map((g) => (
                  <li key={g.id} className="menu-tools-group">
                    <div className="menu-tools-group-heading">
                      <strong>{g.name}</strong>
                      <span>Choose {g.minSelect}–{g.maxSelect}</span>
                    </div>
                    {g.modifiers.length === 0 ? (
                      <p className="menu-tools-no-options">No options added</p>
                    ) : (
                      <ul className="menu-tools-modifiers">
                        {g.modifiers.map((m) => (
                          <li key={m.id}>
                            <span>{m.name}</span>
                            {Number(m.price) > 0 && <strong>+₹{m.price}</strong>}
                          </li>
                        ))}
                      </ul>
                    )}
                    <button className="btn small" onClick={() => addModifier(g)}>Add option</button>
                  </li>
                ))}
              </ul>
            )}
            <form className="menu-tools-add-group" aria-label="Add option group" onSubmit={addGroup}>
              <label>Group name<input name="name" required maxLength={60} placeholder="Toppings" /></label>
              <label>Choose at least<input name="min" type="number" min={0} max={20} defaultValue={0} /></label>
              <label>At most<input name="max" type="number" min={1} max={20} defaultValue={1} /></label>
              <button className="btn primary">Add group</button>
            </form>
          </section>

          {outlet && <PhotoToMenu outletId={outlet} onDone={() => void load(outlet)} />}

          <section className="menu-tools-card menu-tools-import" aria-label="Import menu">
            <div className="menu-tools-card-heading">
              <div>
                <p className="menu-tools-eyebrow">BULK MENU SETUP</p>
                <h3>Import from spreadsheet</h3>
              </div>
              <span className="menu-tools-import-mark" aria-hidden="true">CSV</span>
            </div>
            <p className="menu-tools-helper">Required columns: <code>category, name, price</code>. Optional: <code>food_type, short_code, tax_profile, station</code>. Every row must pass validation.</p>
            <label className="menu-tools-file">CSV file<input type="file" accept=".csv,text/csv" onChange={async (e) => { const f = e.target.files?.[0]; if (!f) return; if (!/\.(csv|txt)$/i.test(f.name) && !f.type.startsWith('text/')) { setCsv(''); e.target.value = ''; setNote(null); setError('This box takes a spreadsheet saved as CSV. For a picture or PDF of your menu, use Photo to menu above.'); return } setError(null); setCsv(await f.text()) }} /></label>
            <label className="menu-tools-csv-label">…or paste it here<textarea rows={2} value={csv} onChange={(e) => setCsv(e.target.value)} /></label>
            <div className="menu-tools-import-actions">
              <button className="btn" disabled={!csv.trim()} onClick={() => doImport(true)}>Check only</button>
              <button className="btn primary" disabled={!csv.trim()} onClick={() => doImport(false)}>Import</button>
            </div>
            {result && (
              result.errors.length === 0 ? (
                <p role="status" className="ok menu-tools-import-result">{result.dryRun ? `All ${result.rows} rows look good.` : `Imported ${result.created} items.`}</p>
              ) : (
                <div role="alert" className="alert menu-tools-import-result">
                  <strong>Nothing was imported. Fix these rows:</strong>
                  <ul>{result.errors.map((x, i) => <li key={i}>Row {x.row}: {x.message}</li>)}</ul>
                </div>
              )
            )}
          </section>
        </div>
      </div>
      {comboFor && outlet && <ComboEditor item={items.find((x) => x.id === comboFor)!} all={items.map((x) => ({ id: x.id, name: x.name, itemKind: pos[x.id]?.itemKind, variants: pos[x.id]?.variants ?? [] }))} onClose={() => setComboFor(null)} onSaved={() => { setNote('Saved.'); void load(outlet) }} />}
    </div>
  )
}
