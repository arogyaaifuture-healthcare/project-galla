import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { when } from '../../lib/format'

type Outlet = { id: string; name: string }
type Counts = { categoriesCreated: number; itemsCreated: number; itemsUpdated: number; skippedOverridden: number; skippedNameExists: number; itemsDeactivated: number; variantsChanged: number; groupsChanged: number }
type Target = { outletId: string; outletName: string; counts: Counts }
type Result = { dryRun: boolean; mode: string; targets: Target[]; runId: string | null }
type Run = { id: string; sourceOutletId: string; mode: string; createdAt: string; targets: Target[] }
type Override = { itemId: string; name: string; fields: string[] }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const FIELD = { name: 'name', base_price: 'price', tax_profile_id: 'tax', station_id: 'kitchen station', available: 'availability', description: 'description', packaging_charge: 'packaging', variants: 'sizes' } as Record<string, string>

function Summary({ t }: { t: Target }) {
  const c = t.counts
  return (
    <li><strong>{t.outletName}</strong>: {c.itemsCreated} new item{c.itemsCreated === 1 ? '' : 's'}, {c.itemsUpdated} updated, {c.skippedOverridden} kept as the outlet changed them
      {c.skippedNameExists > 0 && <>, {c.skippedNameExists} skipped because an item with that name already exists</>}
      {c.itemsDeactivated > 0 && <>, {c.itemsDeactivated} switched off</>}; {c.categoriesCreated} new categor{c.categoriesCreated === 1 ? 'y' : 'ies'}, {c.variantsChanged} size change{c.variantsChanged === 1 ? '' : 's'}, {c.groupsChanged} option change{c.groupsChanged === 1 ? '' : 's'}.</li>
  )
}

/** Screen S25: publish one outlet's menu to the others. Owner only. Prices of rules, combos, barcodes and short codes are not copied. */
export default function CentralMenuPage() {
  const [outlets, setOutlets] = useState<Outlet[] | null>(null)
  const [master, setMaster] = useState(''); const [picked, setPicked] = useState<string[]>([]); const [mode, setMode] = useState('ADD_AND_UPDATE')
  const [result, setResult] = useState<Result | null>(null); const [runs, setRuns] = useState<Run[]>([]); const [overrides, setOverrides] = useState<Record<string, Override[]>>({})
  const [error, setError] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null); const [busy, setBusy] = useState(false)

  const loadRuns = useCallback(async () => { try { setRuns(await api<Run[]>('/central-menu/runs')) } catch (e) { setError(msg(e)) } }, [])
  useEffect(() => { api<Outlet[]>('/outlets').then((l) => { setOutlets(l); if (l[0]) setMaster(l[0].id) }).catch((e) => setError(msg(e))); void loadRuns() }, [loadRuns])
  const loadOverrides = useCallback(async (ids: string[]) => {
    const out: Record<string, Override[]> = {}
    for (const id of ids) { try { out[id] = await api<Override[]>('/central-menu/overrides?outletId=' + id) } catch { out[id] = [] } }
    setOverrides(out)
  }, [])
  useEffect(() => { if (outlets) void loadOverrides(outlets.filter((o) => o.id !== master).map((o) => o.id)) }, [outlets, master, loadOverrides])

  const body = () => ({ sourceOutletId: master, targetOutletIds: picked.filter((p) => p !== master), mode })
  async function go(kind: 'preview' | 'publish') {
    setBusy(true); setError(null); setNote(null)
    try {
      const r = await api<Result>('/central-menu/' + kind, { method: 'POST', body: JSON.stringify(body()) })
      setResult(r)
      if (kind === 'publish') { setNote('Published.'); await loadRuns(); if (outlets) await loadOverrides(outlets.filter((o) => o.id !== master).map((o) => o.id)) }
    } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  async function reset(itemId: string) {
    setBusy(true); setError(null)
    try { await api('/central-menu/items/' + itemId + '/reset', { method: 'POST', body: '{}' }); setNote('Item reset to the master menu.'); if (outlets) await loadOverrides(outlets.filter((o) => o.id !== master).map((o) => o.id)) }
    catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }

  if (!outlets) return <section className="panel">{error ? <div role="alert" className="alert">{error}</div> : <p role="status">Loading…</p>}</section>
  if (outlets.length < 2) return <section className="panel"><h2>Central menu</h2><p className="muted">This restaurant has one outlet, so there is nothing to publish to yet. Adding more outlets from inside the app is not available yet; if you run a second outlet, call or email support and we will set it up.</p></section>
  const others = outlets.filter((o) => o.id !== master)
  const name = (id: string) => outlets.find((o) => o.id === id)?.name ?? 'outlet'
  return (
    <section className="panel" aria-label="Central menu">
      <h2>Central menu</h2>
      <p className="muted">Copies categories, items, sizes and option groups from the master outlet to the others. Price rules, combos, barcodes and short codes are not copied. Anything an outlet changed on its own copy is kept.</p>
      {error && <div role="alert" className="alert">{error}</div>}{note && <p role="status">{note}</p>}
      <label>Master outlet <select value={master} onChange={(e) => { setMaster(e.target.value); setPicked([]); setResult(null) }}>{outlets.map((o) => <option key={o.id} value={o.id}>{o.name}</option>)}</select></label>
      <fieldset><legend>Publish to</legend>
        {others.map((o) => <label key={o.id} style={{ display: 'block' }}><input type="checkbox" checked={picked.includes(o.id)} onChange={(e) => setPicked(e.target.checked ? [...picked, o.id] : picked.filter((p) => p !== o.id))} /> {o.name}</label>)}
      </fieldset>
      <label>Mode <select value={mode} onChange={(e) => setMode(e.target.value)}><option value="ADD_AND_UPDATE">Add new and update existing</option><option value="ADD_ONLY">Add new only</option></select></label>
      <p><button className="btn" disabled={busy || picked.length === 0} onClick={() => void go('preview')}>Preview</button>{' '}
        <button className="btn primary" disabled={busy || picked.length === 0 || !result || result.dryRun === false} onClick={() => void go('publish')}>Publish</button></p>
      {result && <div aria-label={result.dryRun ? 'Preview result' : 'Publish result'}><h3>{result.dryRun ? 'Preview (nothing changed yet)' : 'Published'}</h3><ul>{result.targets.map((t) => <Summary key={t.outletId} t={t} />)}</ul></div>}
      <h3>Changed by an outlet</h3>
      {others.every((o) => (overrides[o.id] ?? []).length === 0) ? <p className="muted">No outlet has changed a published item.</p>
        : others.map((o) => (overrides[o.id] ?? []).length > 0 && (
          <div key={o.id}><strong>{o.name}</strong>
            <ul>{overrides[o.id].map((i) => <li key={i.itemId}>{i.name} <span className="muted">(overridden: {i.fields.map((f) => FIELD[f] ?? f).join(', ')})</span> <button className="btn small" disabled={busy} onClick={() => void reset(i.itemId)}>Reset to master</button></li>)}</ul>
          </div>))}
      <h3>History</h3>
      {runs.length === 0 ? <p className="muted">Nothing published yet.</p> : <ul>{runs.map((r) => <li key={r.id}>{when(r.createdAt)} · from {name(r.sourceOutletId)} · {r.mode === 'ADD_ONLY' ? 'add only' : 'add and update'}<ul>{r.targets.map((t) => <Summary key={t.outletId} t={t} />)}</ul></li>)}</ul>}
    </section>
  )
}
