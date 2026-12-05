import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'
import EverydayBillingCard from './EverydayBillingCard'

type TaxProfile = { id: string; name: string; active: boolean; totalRatePercent: string; components: { name: string; ratePercent: string }[] }
type Billing = { pricesIncludeTax: boolean; roundOffMode: 'NONE' | 'NEAREST_1'; serviceChargePercent: string; serviceChargeTaxProfileId: string | null; cashierDiscountLimitPercent: string }
type Station = { id: string; name: string; active: boolean }
type Area = { id: string; name: string; active: boolean }
type Table = { id: string; areaId: string; name: string; capacity: number; active: boolean; status: string }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** Floor and kitchen setup: tax profiles, kitchen stations, dining areas and tables. */
export default function SetupPage({ isOwner = false }: { isOwner?: boolean }) {
  const [outletId, setOutletId] = useState<string | null>(null)
  const [tax, setTax] = useState<TaxProfile[]>([]); const [stations, setStations] = useState<Station[]>([]); const [areas, setAreas] = useState<Area[]>([]); const [tables, setTables] = useState<Table[]>([])
  const [comps, setComps] = useState([{ name: 'CGST', rate: '2.5' }, { name: 'SGST', rate: '2.5' }])
  const [error, setError] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null)
  const [billing, setBilling] = useState<Billing | null>(null)

  const load = useCallback(async (o: string) => {
    try {
      const [t, s, a, tb, bs] = await Promise.all([api<TaxProfile[]>('/tax-profiles'), api<Station[]>('/stations?outletId=' + o), api<Area[]>('/floor/areas?outletId=' + o), api<Table[]>('/floor/tables?outletId=' + o), api<Billing>('/billing-settings?outletId=' + o)])
      setBilling(bs); setTax(t); setStations(s); setAreas(a); setTables(tb)
    } catch (e) { setError(msg(e)) }
  }, [])
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) { setOutletId(l[0].id); return load(l[0].id) } }).catch((e) => setError(msg(e))) }, [load])

  async function submit(e: FormEvent<HTMLFormElement>, path: string, body: (f: FormData) => unknown) {
    e.preventDefault(); if (!outletId) return; setError(null); const form = e.currentTarget; const f = new FormData(form)
    try { await api(path, { method: 'POST', body: JSON.stringify(body(f)) }); form.reset(); await load(outletId) } catch (x) { setError(msg(x)) }
  }
  async function patch(path: string, body: unknown) { if (!outletId) return; setError(null); try { await api(path, { method: 'PATCH', body: JSON.stringify(body) }); await load(outletId) } catch (x) { setError(msg(x)) } }
  async function saveBilling(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (!outletId || !billing) return; setError(null); setNote(null)
    try { setBilling(await api<Billing>('/billing-settings?outletId=' + outletId, { method: 'PUT', body: JSON.stringify({ pricesIncludeTax: billing.pricesIncludeTax, roundOffMode: billing.roundOffMode, serviceChargePercent: billing.serviceChargePercent, serviceChargeTaxProfileId: billing.serviceChargeTaxProfileId, cashierDiscountLimitPercent: billing.cashierDiscountLimitPercent }) })); setNote('Billing settings saved. They apply to new bills.') } catch (x) { setError(msg(x)) }
  }
  const areaName = (id: string) => areas.find((a) => a.id === id)?.name ?? ''

  return (
    <div className="stack">
      {error && <div role="alert" className="alert">{error}</div>}{note && <div role="status" className="ok">{note}</div>}
      {billing && <section className="panel stack" aria-label="Billing settings"><h2>Billing</h2>
        <p className="muted">These apply to every new bill. Bills already made keep the settings they were made with.</p>
        <form className="row wrap" onSubmit={saveBilling}>
          <label>Menu prices<select value={billing.pricesIncludeTax ? 'yes' : 'no'} onChange={(e) => setBilling({ ...billing, pricesIncludeTax: e.target.value === 'yes' })}><option value="no">Tax is added on top</option><option value="yes">Prices already include tax</option></select></label>
          <label>Service charge %<input value={billing.serviceChargePercent} inputMode="decimal" onChange={(e) => setBilling({ ...billing, serviceChargePercent: e.target.value })} /></label>
          <label>Tax on service charge<select value={billing.serviceChargeTaxProfileId ?? ''} onChange={(e) => setBilling({ ...billing, serviceChargeTaxProfileId: e.target.value || null })}><option value="">No tax</option>{tax.filter((t) => t.active).map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}</select></label>
          <label>Round the total<select value={billing.roundOffMode} onChange={(e) => setBilling({ ...billing, roundOffMode: e.target.value as Billing['roundOffMode'] })}><option value="NEAREST_1">To the nearest rupee</option><option value="NONE">Never</option></select></label>
          <label>Cashier may discount up to %<input value={billing.cashierDiscountLimitPercent} inputMode="decimal" onChange={(e) => setBilling({ ...billing, cashierDiscountLimitPercent: e.target.value })} /></label>
          <button className="btn primary">Save billing settings</button>
        </form></section>}
      {outletId && <EverydayBillingCard outletId={outletId} isOwner={isOwner} taxProfiles={tax} />}
      <section className="panel stack" aria-label="Tax profiles"><h2>Tax</h2>
        <p className="muted">A tax profile is a set of tax parts (for example CGST 2.5 + SGST 2.5). Give each menu item a profile under Menu. Rates are yours to set; old bills keep the rates they were made with.</p>
        {tax.length === 0 ? <p className="muted">No tax profiles yet. Items without a profile are billed without tax.</p> : (
          <table className="tbl"><thead><tr><th>Profile</th><th>Parts</th><th>Total</th><th /></tr></thead><tbody>{tax.map((t) => (
            <tr key={t.id}><td>{t.name}</td><td>{t.components.map((c) => `${c.name} ${c.ratePercent}%`).join(' + ')}</td><td>{t.totalRatePercent}%</td><td><button className="btn small" onClick={() => patch('/tax-profiles/' + t.id, { active: !t.active })}>{t.active ? 'Turn off' : 'Turn on'}</button></td></tr>))}</tbody></table>)}
        <form className="stack" aria-label="Add tax profile" onSubmit={(e) => submit(e, '/tax-profiles', (f) => ({ name: f.get('name'), components: comps.filter((c) => c.name.trim()).map((c) => ({ name: c.name.trim(), ratePercent: c.rate })) }))}>
          <h3>Add a tax profile</h3>
          <label>Name<input name="name" required maxLength={80} placeholder="GST 5%" /></label>
          {comps.map((c, i) => <div className="row" key={i}><label>Part {i + 1} name<input value={c.name} onChange={(e) => setComps(comps.map((x, j) => (j === i ? { ...x, name: e.target.value } : x)))} maxLength={40} /></label><label>Rate %<input value={c.rate} inputMode="decimal" onChange={(e) => setComps(comps.map((x, j) => (j === i ? { ...x, rate: e.target.value } : x)))} /></label></div>)}
          <div className="row"><button type="button" className="btn" disabled={comps.length >= 6} onClick={() => setComps([...comps, { name: '', rate: '0' }])}>Add a part</button><button className="btn primary">Save profile</button></div>
        </form>
      </section>
      <section className="panel stack" aria-label="Kitchen stations"><h2>Kitchen stations</h2>
        <p className="muted">Each station gets its own kitchen ticket (KOT), for example Tandoor, Wok, Bar.</p>
        <ul className="plain">{stations.map((s) => <li key={s.id} className="row"><span className="grow">{s.name}{s.active ? '' : ' (off)'}</span><button className="btn small" onClick={() => patch('/stations/' + s.id, { active: !s.active })}>{s.active ? 'Turn off' : 'Turn on'}</button></li>)}</ul>
        <form className="row wrap" aria-label="Add station" onSubmit={(e) => submit(e, '/stations', (f) => ({ outletId, name: f.get('name') }))}><label>Station name<input name="name" required maxLength={60} /></label><button className="btn primary">Add station</button></form>
      </section>
      <section className="panel stack" aria-label="Floor"><h2>Dining areas and tables</h2>
        <ul className="plain">{areas.map((a) => <li key={a.id}><strong>{a.name}</strong>{a.active ? '' : ' (off)'}: {tables.filter((t) => t.areaId === a.id).map((t) => t.name).join(', ') || 'no tables yet'}</li>)}</ul>
        <form className="row wrap" aria-label="Add area" onSubmit={(e) => submit(e, '/floor/areas', (f) => ({ outletId, name: f.get('name') }))}><label>Area name<input name="name" required maxLength={60} placeholder="AC Hall" /></label><button className="btn primary">Add area</button></form>
        {areas.length > 0 && <form className="row wrap" aria-label="Add table" onSubmit={(e) => submit(e, '/floor/tables', (f) => ({ outletId, areaId: f.get('areaId'), name: f.get('name'), capacity: Number(f.get('capacity')) || 4 }))}>
          <label>Area<select name="areaId" required>{areas.filter((a) => a.active).map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}</select></label>
          <label>Table name<input name="name" required maxLength={30} placeholder="T1" /></label><label>Seats<input name="capacity" type="number" min={1} max={100} defaultValue={4} /></label><button className="btn primary">Add table</button></form>}
        {tables.length > 0 && <table className="tbl"><thead><tr><th>Table</th><th>Area</th><th>Seats</th><th>Now</th><th /></tr></thead><tbody>{tables.map((t) => <tr key={t.id}><td>{t.name}</td><td>{areaName(t.areaId)}</td><td>{t.capacity}</td><td>{t.status === 'FREE' ? 'Free' : 'In use'}</td><td><button className="btn small" disabled={t.status !== 'FREE' && t.active} onClick={() => patch('/floor/tables/' + t.id, { active: !t.active })}>{t.active ? 'Turn off' : 'Turn on'}</button></td></tr>)}</tbody></table>}
      </section>
    </div>
  )
}
