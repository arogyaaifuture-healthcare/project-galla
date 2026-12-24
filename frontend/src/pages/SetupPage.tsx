import WhatsappAutoCard from './WhatsappAutoCard'
import GettingStarted from '../components/GettingStarted'
import TableQrCard from './TableQrCard'
import { useCallback, useEffect, useMemo, useState, type FormEvent, type KeyboardEvent } from 'react'
import { api, ApiError } from '../lib/api'
import EverydayBillingCard from './EverydayBillingCard'
import Pagination from '../components/Pagination'
import './setup.css'

type TaxProfile = { id: string; name: string; active: boolean; totalRatePercent: string; components: { name: string; ratePercent: string }[] }
type Billing = { pricesIncludeTax: boolean; roundOffMode: 'NONE' | 'NEAREST_1'; serviceChargePercent: string; serviceChargeTaxProfileId: string | null; cashierDiscountLimitPercent: string }
type Station = { id: string; name: string; active: boolean }
type Area = { id: string; name: string; active: boolean }
type Table = { id: string; areaId: string; name: string; capacity: number; active: boolean; status: string }
type Tab = 'billing' | 'reasons' | 'tax' | 'stations' | 'floor'
const TAX_PAGE_SIZE = 4; const STATION_PAGE_SIZE = 6; const TABLE_PAGE_SIZE = 4; const AREA_TABLES_SHOWN = 8
const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
const clampPage = (page: number, total: number, size: number) => Math.min(page, Math.max(1, Math.ceil(total / size)))
const slice = <T,>(list: T[], page: number, size: number) => list.slice((clampPage(page, list.length, size) - 1) * size, clampPage(page, list.length, size) * size)

/** Floor and kitchen setup: tax profiles, kitchen stations, dining areas and tables. */
export default function SetupPage({ isOwner = false, onGo }: { isOwner?: boolean; onGo?: (page: string) => void }) {
  const [outletId, setOutletId] = useState<string | null>(null)
  const [tax, setTax] = useState<TaxProfile[]>([]); const [stations, setStations] = useState<Station[]>([]); const [areas, setAreas] = useState<Area[]>([]); const [tables, setTables] = useState<Table[]>([])
  const [comps, setComps] = useState([{ name: 'CGST', rate: '2.5' }, { name: 'SGST', rate: '2.5' }])
  const [error, setError] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null)
  const [billing, setBilling] = useState<Billing | null>(null)
  const [loaded, setLoaded] = useState(false)
  const [tab, setTab] = useState<Tab>('billing')
  const [billingVersion, setBillingVersion] = useState(0)
  const [taxPage, setTaxPage] = useState(1); const [stationPage, setStationPage] = useState(1); const [tablePage, setTablePage] = useState(1); const [areaFilter, setAreaFilter] = useState('all')

  const load = useCallback(async (o: string) => {
    try {
      // Each part loads on its own: one failing request must not blank the other tabs.
      const [t, s, a, tb, bs] = await Promise.allSettled([api<TaxProfile[]>('/tax-profiles'), api<Station[]>('/stations?outletId=' + o), api<Area[]>('/floor/areas?outletId=' + o), api<Table[]>('/floor/tables?outletId=' + o), api<Billing>('/billing-settings?outletId=' + o)])
      if (bs.status === 'fulfilled') setBilling(bs.value)
      if (t.status === 'fulfilled') setTax(t.value)
      if (s.status === 'fulfilled') setStations(s.value)
      if (a.status === 'fulfilled') setAreas(a.value)
      if (tb.status === 'fulfilled') setTables(tb.value)
      const failed = [['billing', bs], ['tax', t], ['kitchen stations', s], ['areas', a], ['tables', tb]].filter(([, r]) => (r as PromiseSettledResult<unknown>).status === 'rejected') as [string, PromiseRejectedResult][]
      setError(failed.length ? 'Could not load: ' + failed.map(([n]) => n).join(', ') + '. ' + msg(failed[0][1].reason) : null)
    } catch (e) { setError(msg(e)) } finally { setLoaded(true) }
  }, [])
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) { setOutletId(l[0].id); return load(l[0].id) } setLoaded(true) }).catch((e) => { setError(msg(e)); setLoaded(true) }) }, [load])

  async function submit(e: FormEvent<HTMLFormElement>, path: string, body: (f: FormData) => unknown) {
    e.preventDefault(); if (!outletId) return; setError(null); const form = e.currentTarget; const f = new FormData(form)
    try { await api(path, { method: 'POST', body: JSON.stringify(body(f)) }); form.reset(); await load(outletId) } catch (x) { setError(msg(x)) }
  }
  async function patch(path: string, body: unknown) { if (!outletId) return; setError(null); try { await api(path, { method: 'PATCH', body: JSON.stringify(body) }); await load(outletId) } catch (x) { setError(msg(x)) } }
  async function saveBilling(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (!outletId || !billing) return; setError(null); setNote(null)
    try {
      setBilling(await api<Billing>('/billing-settings?outletId=' + outletId, { method: 'PUT', body: JSON.stringify({ pricesIncludeTax: billing.pricesIncludeTax, roundOffMode: billing.roundOffMode, serviceChargePercent: billing.serviceChargePercent, serviceChargeTaxProfileId: billing.serviceChargeTaxProfileId, cashierDiscountLimitPercent: billing.cashierDiscountLimitPercent }) }))
      setNote('Billing settings saved. They apply to new bills.')
      setBillingVersion((v) => v + 1)   // the everyday-billing card sends every field when it saves, so it must start from what was just stored
    } catch (x) { setError(msg(x)) }
  }
  const areaName = (id: string) => areas.find((a) => a.id === id)?.name ?? ''
  const activeAreas = areas.filter((a) => a.active)
  const taxTotal = comps.reduce((sum, c) => sum + (Number(c.rate) || 0), 0)
  const filteredTables = useMemo(() => (areaFilter === 'all' ? tables : tables.filter((t) => t.areaId === areaFilter)), [tables, areaFilter])
  const count = (list: { active: boolean }[]) => (loaded ? list.filter((x) => x.active).length : '…')
  const tabs: { id: Tab; icon: string; label: string; count?: number }[] = [
    { id: 'billing', icon: '💳', label: 'Billing' }, { id: 'reasons', icon: '📋', label: 'Reasons & access' },
    { id: 'tax', icon: '🧾', label: 'Tax', count: tax.length }, { id: 'stations', icon: '🍳', label: 'Kitchen stations', count: stations.length }, { id: 'floor', icon: '🪑', label: 'Floor', count: tables.length },
  ]
  const moveTab = (e: KeyboardEvent<HTMLButtonElement>, index: number) => {
    const next = e.key === 'ArrowRight' ? (index + 1) % tabs.length : e.key === 'ArrowLeft' ? (index + tabs.length - 1) % tabs.length : e.key === 'Home' ? 0 : e.key === 'End' ? tabs.length - 1 : -1
    if (next < 0) return
    e.preventDefault(); setTab(tabs[next].id); document.getElementById('setup-tab-' + tabs[next].id)?.focus()
  }

  return (
    <div className="setup">
      <header className="setup-heading">
        <div className="setup-title">
          <span className="setup-mark" aria-hidden="true">🎛️</span>
          <div>
            <p className="setup-eyebrow">OUTLET SETUP</p>
            <h2>Setup</h2>
            <p>Billing rules, tax, kitchen stations and the dining floor.</p>
          </div>
        </div>
        <div className="setup-stats" aria-label="Setup overview">
          <article><span>Active tax profiles</span><strong>{count(tax)}</strong></article>
          <article><span>Active stations</span><strong>{count(stations)}</strong></article>
          <article><span>Active areas</span><strong>{count(areas)}</strong></article>
          <article><span>Active tables</span><strong>{count(tables)}</strong></article>
        </div>
      </header>
      <GettingStarted onGo={onGo} />

      {(error || note) && (
        <div className="setup-feedback">
          {error && <div role="alert" className="alert">{error}</div>}
          {note && <div role="status" className="ok">{note}</div>}
        </div>
      )}

      <div className="setup-tabs" role="tablist" aria-label="Setup sections">
        {tabs.map((t, i) => (
          <button key={t.id} id={'setup-tab-' + t.id} type="button" role="tab" aria-selected={tab === t.id} aria-controls={'setup-panel-' + t.id} tabIndex={tab === t.id ? 0 : -1} className="setup-tab" onClick={() => setTab(t.id)} onKeyDown={(e) => moveTab(e, i)}>
            <span aria-hidden="true">{t.icon}</span>{t.label}{loaded && t.count !== undefined && <span className="setup-tab-count" aria-label={`${t.count} total`}>{t.count}</span>}
          </button>
        ))}
      </div>

      <div id="setup-panel-billing" role="tabpanel" aria-labelledby="setup-tab-billing" className="setup-panel setup-panel-pair" hidden={tab !== 'billing'}>
        <section className="setup-card setup-billing" aria-label="Billing settings">
          <div className="setup-card-heading"><div><p className="setup-eyebrow">BILL CALCULATION</p><h3>Billing</h3></div></div>
          <p className="setup-helper">These apply to every new bill. Bills already made keep the settings they were made with.</p>
          {billing ? (
            <form className="setup-form" onSubmit={saveBilling}>
              <div className="setup-grow setup-form-body">
                <div className="setup-fields">
                  <label>Menu prices<select value={billing.pricesIncludeTax ? 'yes' : 'no'} onChange={(e) => setBilling({ ...billing, pricesIncludeTax: e.target.value === 'yes' })}><option value="no">Tax is added on top</option><option value="yes">Prices already include tax</option></select></label>
                  <label>Round the total<select value={billing.roundOffMode} onChange={(e) => setBilling({ ...billing, roundOffMode: e.target.value as Billing['roundOffMode'] })}><option value="NEAREST_1">To the nearest rupee</option><option value="NONE">Never</option></select></label>
                  <label>Service charge %<input value={billing.serviceChargePercent} inputMode="decimal" onChange={(e) => setBilling({ ...billing, serviceChargePercent: e.target.value })} /></label>
                  <label>Tax on service charge<select value={billing.serviceChargeTaxProfileId ?? ''} onChange={(e) => setBilling({ ...billing, serviceChargeTaxProfileId: e.target.value || null })}><option value="">No tax</option>{tax.filter((t) => t.active).map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}</select></label>
                  <label>Cashier may discount up to %<input value={billing.cashierDiscountLimitPercent} inputMode="decimal" onChange={(e) => setBilling({ ...billing, cashierDiscountLimitPercent: e.target.value })} /></label>
                </div>
              </div>
              <div className="setup-form-actions"><button className="btn primary">Save billing settings</button></div>
            </form>
          ) : <p className="setup-loading" role="status">{loaded ? 'Billing settings could not be loaded.' : 'Loading billing settings…'}</p>}
        </section>
        {outletId && <EverydayBillingCard key={billingVersion} outletId={outletId} isOwner={isOwner} taxProfiles={tax} part="switches" />}
        {outletId && <TableQrCard outletId={outletId} />}
        {outletId && isOwner && <WhatsappAutoCard outletId={outletId} />}
      </div>

      <div id="setup-panel-reasons" role="tabpanel" aria-labelledby="setup-tab-reasons" className={'setup-panel' + (isOwner ? ' setup-panel-access' : ' setup-panel-single')} hidden={tab !== 'reasons'}>
        {outletId && <EverydayBillingCard outletId={outletId} isOwner={isOwner} taxProfiles={tax} part="reasons" />}
      </div>

      <div id="setup-panel-tax" role="tabpanel" aria-labelledby="setup-tab-tax" className="setup-panel setup-panel-split" hidden={tab !== 'tax'}>
        <section className="setup-card setup-tax" aria-label="Tax profiles">
          <div className="setup-card-heading"><div><p className="setup-eyebrow">TAX PROFILES</p><h3>Tax</h3></div><span className="setup-count">{loaded ? `${tax.length} profile${tax.length === 1 ? '' : 's'}` : 'Loading'}</span></div>
          <p className="setup-helper">A tax profile is a set of tax parts (for example CGST 2.5 + SGST 2.5). Give each menu item a profile under Menu tools. Rates are yours to set; old bills keep the rates they were made with.</p>
          {tax.length === 0 ? (
            <div className="setup-empty"><span aria-hidden="true">🧾</span><strong>{loaded ? 'No tax profiles' : 'Loading tax profiles'}</strong><p>{loaded ? 'No tax profiles yet. Items without a profile are billed without tax.' : 'Your tax profiles will appear here shortly.'}</p></div>
          ) : (
            <div className="setup-results">
              <div className="setup-table-wrap" role="region" aria-label="Tax profile table" tabIndex={0}>
                <table className="tbl setup-table"><thead><tr><th>Profile</th><th>Parts</th><th>Total</th><th>Status</th><th><span className="sr-only">Action</span></th></tr></thead><tbody>{slice(tax, taxPage, TAX_PAGE_SIZE).map((t) => (
                  <tr key={t.id}><td className="setup-name">{t.name}</td><td>{t.components.map((c) => `${c.name} ${c.ratePercent}%`).join(' + ')}</td><td>{t.totalRatePercent}%</td><td><span className={'setup-pill' + (t.active ? '' : ' off')}>{t.active ? 'On' : 'Off'}</span></td>
                    <td><button className="btn small" aria-label={`${t.active ? 'Turn off' : 'Turn on'} ${t.name}`} onClick={() => patch('/tax-profiles/' + t.id, { active: !t.active })}>{t.active ? 'Turn off' : 'Turn on'}</button></td></tr>))}</tbody></table>
              </div>
              <Pagination page={clampPage(taxPage, tax.length, TAX_PAGE_SIZE)} pageSize={TAX_PAGE_SIZE} totalItems={tax.length} label="Tax profiles" onPageChange={setTaxPage} />
            </div>
          )}
        </section>
        <section className="setup-card setup-add">
          <form className="setup-form" aria-label="Add tax profile" onSubmit={(e) => submit(e, '/tax-profiles', (f) => ({ name: f.get('name'), components: comps.filter((c) => c.name.trim()).map((c) => ({ name: c.name.trim(), ratePercent: c.rate })) }))}>
            <div className="setup-card-heading"><div><p className="setup-eyebrow">NEW PROFILE</p><h3>Add a tax profile</h3></div></div>
            <div className="setup-grow setup-form-body">
              <label>Name<input name="name" required maxLength={80} placeholder="GST 5%" /></label>
              {comps.map((c, i) => <div className="setup-part" key={i}><label>Part {i + 1} name<input value={c.name} onChange={(e) => setComps(comps.map((x, j) => (j === i ? { ...x, name: e.target.value } : x)))} maxLength={40} /></label><label>Rate %<input value={c.rate} inputMode="decimal" onChange={(e) => setComps(comps.map((x, j) => (j === i ? { ...x, rate: e.target.value } : x)))} /></label></div>)}
            </div>
            <p className={'setup-total' + (taxTotal > 100 ? ' over' : '')} role="status">Total {Number(taxTotal.toFixed(3))}%{taxTotal > 100 ? ' — a profile cannot exceed 100%' : ''}</p>
            <div className="setup-form-actions"><button type="button" className="btn" disabled={comps.length >= 6} onClick={() => setComps([...comps, { name: '', rate: '0' }])}>Add a part</button><button className="btn primary">Save profile</button></div>
          </form>
        </section>
      </div>

      <div id="setup-panel-stations" role="tabpanel" aria-labelledby="setup-tab-stations" className="setup-panel setup-panel-split" hidden={tab !== 'stations'}>
        <section className="setup-card setup-stations" aria-label="Kitchen stations">
          <div className="setup-card-heading"><div><p className="setup-eyebrow">KITCHEN TICKETS</p><h3>Kitchen stations</h3></div><span className="setup-count">{loaded ? `${stations.length} station${stations.length === 1 ? '' : 's'}` : 'Loading'}</span></div>
          <p className="setup-helper">Each station gets its own kitchen ticket (KOT), for example Tandoor, Wok, Bar.</p>
          {stations.length === 0 ? (
            <div className="setup-empty"><span aria-hidden="true">🍳</span><strong>{loaded ? 'No kitchen stations yet' : 'Loading stations'}</strong><p>{loaded ? 'Add a station, for example Tandoor, Wok or Bar.' : 'Your stations will appear here shortly.'}</p></div>
          ) : (
            <div className="setup-results">
              <ul className="setup-tiles setup-grow">{slice(stations, stationPage, STATION_PAGE_SIZE).map((s) => (
                <li key={s.id} className="setup-tile"><div className="setup-tile-main"><strong>{s.name}</strong><span className={'setup-pill' + (s.active ? '' : ' off')}>{s.active ? 'On' : 'Off'}</span></div>
                  <button className="btn small" aria-label={`${s.active ? 'Turn off' : 'Turn on'} ${s.name}`} onClick={() => patch('/stations/' + s.id, { active: !s.active })}>{s.active ? 'Turn off' : 'Turn on'}</button></li>))}</ul>
              <Pagination page={clampPage(stationPage, stations.length, STATION_PAGE_SIZE)} pageSize={STATION_PAGE_SIZE} totalItems={stations.length} label="Kitchen stations" onPageChange={setStationPage} />
            </div>
          )}
        </section>
        <section className="setup-card setup-add">
          <form className="setup-form" aria-label="Add station" onSubmit={(e) => submit(e, '/stations', (f) => ({ outletId, name: f.get('name') }))}>
            <div className="setup-card-heading"><div><p className="setup-eyebrow">NEW STATION</p><h3>Add a station</h3></div></div>
            <div className="setup-grow setup-form-body"><label>Station name<input name="name" required maxLength={60} /></label></div>
            <div className="setup-form-actions"><button className="btn primary">Add station</button></div>
          </form>
        </section>
      </div>

      <div id="setup-panel-floor" role="tabpanel" aria-labelledby="setup-tab-floor" className="setup-panel setup-panel-floor" hidden={tab !== 'floor'}>
        <section className="setup-card setup-areas" aria-label="Floor">
          <div className="setup-card-heading"><div><p className="setup-eyebrow">DINING FLOOR</p><h3>Dining areas</h3></div><span className="setup-count">{loaded ? `${areas.length} area${areas.length === 1 ? '' : 's'}` : 'Loading'}</span></div>
          {areas.length === 0 ? (
            <div className="setup-empty"><span aria-hidden="true">🪑</span><strong>{loaded ? 'No dining areas yet' : 'Loading dining areas'}</strong><p>{loaded ? 'Add an area such as AC Hall, then add tables to it.' : 'Your dining areas will appear here shortly.'}</p></div>
          ) : (
            <ul className="setup-list setup-grow setup-area-list">{areas.map((a) => {
              const own = tables.filter((t) => t.areaId === a.id)
              return (
                <li key={a.id} className="setup-area">
                  <div className="setup-area-head"><strong>{a.name}</strong><span className={'setup-pill' + (a.active ? '' : ' off')}>{a.active ? 'On' : 'Off'}</span><span className="setup-count">{own.length} table{own.length === 1 ? '' : 's'}</span></div>
                  {own.length === 0 ? <p className="setup-no-tables">No tables yet</p> : <div className="setup-chips">{own.slice(0, AREA_TABLES_SHOWN).map((t) => <span key={t.id} className="setup-chip">{t.name}</span>)}{own.length > AREA_TABLES_SHOWN && <span className="setup-chip more">+{own.length - AREA_TABLES_SHOWN} more</span>}</div>}
                </li>
              )
            })}</ul>
          )}
          <form className="setup-inline-form" aria-label="Add area" onSubmit={(e) => submit(e, '/floor/areas', (f) => ({ outletId, name: f.get('name') }))}>
            <label>Area name<input name="name" required maxLength={60} placeholder="AC Hall" /></label><button className="btn primary">Add area</button>
          </form>
        </section>

        <section className="setup-card setup-tables" aria-label="Tables">
          <div className="setup-card-heading"><div><p className="setup-eyebrow">SEATING</p><h3>Tables</h3></div><span className="setup-count">{loaded ? `${filteredTables.length} table${filteredTables.length === 1 ? '' : 's'}` : 'Loading'}</span></div>
          {areas.length > 0 && (
            <form className="setup-inline-form setup-table-form" aria-label="Add table" onSubmit={(e) => submit(e, '/floor/tables', (f) => ({ outletId, areaId: f.get('areaId'), name: f.get('name'), capacity: Number(f.get('capacity')) || 4 }))}>
              <label>Area<select name="areaId" required>{activeAreas.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}</select></label>
              <label>Table name<input name="name" required maxLength={30} placeholder="T1" /></label>
              <label>Seats<input name="capacity" type="number" min={1} max={100} defaultValue={4} /></label>
              <button className="btn primary">Add table</button>
            </form>
          )}
          {tables.length > 0 && (
            <div className="setup-filter-chips" role="group" aria-label="Filter tables by area">
              <button type="button" className={areaFilter === 'all' ? 'on' : ''} aria-pressed={areaFilter === 'all'} onClick={() => { setAreaFilter('all'); setTablePage(1) }}>All areas</button>
              {areas.map((a) => <button key={a.id} type="button" className={areaFilter === a.id ? 'on' : ''} aria-pressed={areaFilter === a.id} onClick={() => { setAreaFilter(a.id); setTablePage(1) }}>{a.name}</button>)}
            </div>
          )}
          {tables.length === 0 ? (
            <div className="setup-empty"><span aria-hidden="true">🪑</span><strong>{loaded ? 'No tables yet' : 'Loading tables'}</strong><p>{loaded ? (areas.length === 0 ? 'Add a dining area first, then add tables to it.' : 'Add your first table above.') : 'Your tables will appear here shortly.'}</p></div>
          ) : filteredTables.length === 0 ? (
            <div className="setup-empty"><strong>No tables in this area yet</strong><p>Choose another area or add a table to it.</p></div>
          ) : (
            <div className="setup-results">
              <div className="setup-table-wrap" role="region" aria-label="Table list" tabIndex={0}>
                <table className="tbl setup-table"><thead><tr><th>Table</th><th>Area</th><th>Seats</th><th>Now</th><th><span className="sr-only">Action</span></th></tr></thead><tbody>{slice(filteredTables, tablePage, TABLE_PAGE_SIZE).map((t) => {
                  const locked = t.status !== 'FREE' && t.active
                  return (
                    <tr key={t.id}><td className="setup-name">{t.name}{!t.active && <span className="setup-pill off">Off</span>}</td><td>{areaName(t.areaId)}</td><td>{t.capacity}</td><td><span className={'setup-pill' + (t.status === 'FREE' ? '' : ' busy')}>{t.status === 'FREE' ? 'Free' : 'In use'}</span></td>
                      <td><button className="btn small" disabled={locked} title={locked ? 'This table has a running order and cannot be turned off' : undefined} aria-label={`${t.active ? 'Turn off' : 'Turn on'} ${t.name} in ${areaName(t.areaId)}`} onClick={() => patch('/floor/tables/' + t.id, { active: !t.active })}>{t.active ? 'Turn off' : 'Turn on'}</button></td></tr>
                  )
                })}</tbody></table>
              </div>
              <Pagination page={clampPage(tablePage, filteredTables.length, TABLE_PAGE_SIZE)} pageSize={TABLE_PAGE_SIZE} totalItems={filteredTables.length} label="Tables" onPageChange={setTablePage} />
            </div>
          )}
        </section>
      </div>
    </div>
  )
}
