import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'

type Tax = { id: string; name: string; active: boolean }
type Settings = {
  pricesIncludeTax: boolean; roundOffMode: string; serviceChargePercent: string; serviceChargeTaxProfileId: string | null; cashierDiscountLimitPercent: string
  packagingMode: 'NONE' | 'FLAT_PER_ORDER' | 'PER_ITEM'; packagingFlatCharge: string; packagingOrderTypes: string[]; packagingTaxProfileId: string | null
  ncTaxMode: 'ZERO_TAX' | 'TAX_ON_LIST_PRICE'; openItemsEnabled: boolean; openItemMaxPrice: string; tipsEnabled: boolean; shiftsRequired: boolean; creditSalesEnabled: boolean
}
type Reason = { id: string; kind: string; code: string; label: string; active: boolean }
type Perm = { role: string; permission: string; allowed: boolean; custom: boolean }
/** switches = packaging and other billing switches; reasons = open-item permissions and reason lists; all = both together. */
type Part = 'all' | 'switches' | 'reasons'
const KINDS: [string, string][] = [['NC', 'Complimentary (no charge) bills'], ['REFUND', 'Refunds'], ['CASH_MOVEMENT', 'Cash in and out of the drawer'], ['CREDIT_ADJUSTMENT', 'Adjustments to customer dues']]
const ORDER_TYPES: [string, string][] = [['DINE_IN', 'Dine-in'], ['TAKEAWAY', 'Takeaway'], ['DELIVERY', 'Delivery']]
const ROLE_NAMES: Record<string, string> = { OWNER: 'Owner', MANAGER: 'Manager', CASHIER: 'Cashier', CAPTAIN: 'Captain', KITCHEN: 'Kitchen', RIDER: 'Rider', INVENTORY: 'Inventory' }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** Everyday-billing switches (packaging, complimentary bills, open items, tips, shifts, credit), reason-code lists and who may add open items. */
export default function EverydayBillingCard({ outletId, isOwner, taxProfiles, part = 'all' }: { outletId: string; isOwner: boolean; taxProfiles: Tax[]; part?: Part }) {
  const withSwitches = part !== 'reasons'; const withReasons = part !== 'switches'
  const [s, setS] = useState<Settings | null>(null); const [reasons, setReasons] = useState<Reason[]>([]); const [perms, setPerms] = useState<Perm[]>([]); const [reasonsLoaded, setReasonsLoaded] = useState(false)
  const [error, setError] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null)

  const load = useCallback(async () => {
    try {
      const [bs, rc] = await Promise.all([withSwitches ? api<Settings>('/billing-settings?outletId=' + outletId) : Promise.resolve(null), withReasons ? api<Reason[]>('/reason-codes') : Promise.resolve(null)])
      if (bs) setS(bs)
      if (rc) { setReasons(rc); setReasonsLoaded(true) }
      if (withReasons && isOwner) setPerms(await api<Perm[]>(`/outlets/${outletId}/role-permissions`))
    } catch (e) { setError(msg(e)) }
  }, [outletId, isOwner, withSwitches, withReasons])
  useEffect(() => { void load() }, [load])

  async function save(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (!s) return; setError(null); setNote(null)
    try { setS(await api<Settings>('/billing-settings?outletId=' + outletId, { method: 'PUT', body: JSON.stringify(s) })); setNote('Saved. These apply to new bills.') } catch (x) { setError(msg(x)) }
  }
  async function addReason(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const form = e.currentTarget; const f = new FormData(form); setError(null)
    const label = String(f.get('label') ?? '').trim(); const code = label.toUpperCase().replace(/[^A-Z0-9]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 30)
    try { await api('/reason-codes', { method: 'POST', body: JSON.stringify({ kind: f.get('kind'), code, label }) }); form.reset(); await load() } catch (x) { setError(msg(x)) }
  }
  async function toggleReason(r: Reason) { setError(null); try { await api('/reason-codes/' + r.id, { method: 'PUT', body: JSON.stringify({ active: !r.active }) }); await load() } catch (x) { setError(msg(x)) } }
  async function setPerm(p: Perm, allowed: boolean) {
    setError(null)
    try { setPerms(await api<Perm[]>(`/outlets/${outletId}/role-permissions`, { method: 'PUT', body: JSON.stringify({ permissions: [{ role: p.role, permission: p.permission, allowed }] }) })) } catch (x) { setError(msg(x)) }
  }
  const ready = (!withSwitches || s) && (!withReasons || reasonsLoaded)
  if (!ready || (withSwitches && !s)) return error ? <div role="alert" className="alert">{error}</div> : <p className="setup-loading" role="status">Loading billing settings…</p>
  const set = (patch: Partial<Settings>) => s && setS({ ...s, ...patch })
  const toggleType = (t: string) => s && set({ packagingOrderTypes: (s.packagingOrderTypes ?? []).includes(t) ? (s.packagingOrderTypes ?? []).filter((x) => x !== t) : [...(s.packagingOrderTypes ?? []), t] })
  const feedback = (error || note) && <div className="setup-feedback">{error && <div role="alert" className="alert">{error}</div>}{note && <div role="status" className="ok">{note}</div>}</div>

  return (
    <>
      {withSwitches && s && (
        <section className="setup-card setup-switches" aria-label="Everyday billing">
          <div className="setup-card-heading"><div><p className="setup-eyebrow">PACKAGING & SWITCHES</p><h3>Everyday billing</h3></div></div>
          {feedback}
          {!isOwner && <p className="setup-helper">Only the owner can change these. You can see how they are set.</p>}
          <form className="setup-form" onSubmit={save}>
            <div className="setup-grow setup-form-body">
              <fieldset className="setup-fieldset" disabled={!isOwner}><legend>Packaging charge</legend>
                <div className="setup-fields">
                  <label>Charge<select value={s.packagingMode} onChange={(e) => set({ packagingMode: e.target.value as Settings['packagingMode'] })}><option value="NONE">None</option><option value="FLAT_PER_ORDER">One flat amount per order</option><option value="PER_ITEM">Per item (set on each menu item)</option></select></label>
                  {s.packagingMode === 'FLAT_PER_ORDER' && <label>Amount (₹)<input value={s.packagingFlatCharge} inputMode="decimal" onChange={(e) => set({ packagingFlatCharge: e.target.value })} /></label>}
                  {s.packagingMode !== 'NONE' && <label>Tax on packaging<select value={s.packagingTaxProfileId ?? ''} onChange={(e) => set({ packagingTaxProfileId: e.target.value || null })}><option value="">No tax</option>{taxProfiles.filter((t) => t.active).map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}</select></label>}
                </div>
                {s.packagingMode !== 'NONE' && <div className="setup-chips" role="group" aria-label="Packaging applies to">{ORDER_TYPES.map(([v, l]) => <label key={v} className="setup-check"><input type="checkbox" checked={(s.packagingOrderTypes ?? []).includes(v)} onChange={() => toggleType(v)} /> {l}</label>)}</div>}
              </fieldset>
              <fieldset className="setup-fieldset" disabled={!isOwner}><legend>Other switches</legend>
                <div className="setup-fields">
                  <label>Complimentary bills<select value={s.ncTaxMode} onChange={(e) => set({ ncTaxMode: e.target.value as Settings['ncTaxMode'] })}><option value="ZERO_TAX">No tax on the bill</option><option value="TAX_ON_LIST_PRICE">Record the tax on the list price</option></select></label>
                  {s.openItemsEnabled && <label>Highest open item price (₹)<input value={s.openItemMaxPrice} inputMode="decimal" onChange={(e) => set({ openItemMaxPrice: e.target.value })} /></label>}
                </div>
                <div className="setup-checks">
                  <label className="setup-check"><input type="checkbox" checked={s.openItemsEnabled} onChange={(e) => set({ openItemsEnabled: e.target.checked })} /> Allow open items (name and price typed at order time)</label>
                  <label className="setup-check"><input type="checkbox" checked={s.tipsEnabled} onChange={(e) => set({ tipsEnabled: e.target.checked })} /> Accept tips</label>
                  <label className="setup-check"><input type="checkbox" checked={s.shiftsRequired} onChange={(e) => set({ shiftsRequired: e.target.checked })} /> Cashiers must open a shift before taking payments</label>
                  <label className="setup-check"><input type="checkbox" checked={s.creditSalesEnabled} onChange={(e) => set({ creditSalesEnabled: e.target.checked })} /> Allow sales on credit (dues)</label>
                </div>
              </fieldset>
            </div>
            {isOwner && <div className="setup-form-actions"><button className="btn primary">Save everyday billing settings</button></div>}
          </form>
        </section>
      )}

      {withReasons && (<>
        {isOwner && (
          <section className="setup-card setup-access" role="group" aria-label="Who can add open items">
            <div className="setup-card-heading"><div><p className="setup-eyebrow">PERMISSIONS</p><h3>Who can add open items</h3></div></div>
            <p className="setup-helper">Owner and manager can by default. The owner can always add them.</p>
            <ul className="setup-list setup-grow">{perms.filter((p) => p.permission === 'OPEN_ITEM').map((p) => (
              <li key={p.role} className="setup-row"><strong>{ROLE_NAMES[p.role] ?? p.role}</strong>
                {p.role === 'OWNER' ? <span className="setup-pill">Always</span> : <label className="setup-check"><input type="checkbox" checked={p.allowed} aria-label={`${ROLE_NAMES[p.role] ?? p.role} may add open items`} onChange={(e) => void setPerm(p, e.target.checked)} /> Allowed</label>}</li>))}</ul>
          </section>
        )}
        <section className="setup-card setup-reasons" role="group" aria-label="Reason lists">
          <div className="setup-card-heading"><div><p className="setup-eyebrow">REASON CODES</p><h3>Reason lists</h3></div></div>
          {!withSwitches && feedback}
          <p className="setup-helper">Staff pick one of these when they give away a bill, refund, move cash or adjust dues. Turn a reason off instead of deleting it so old records stay readable.</p>
          <div className="setup-grow setup-reason-groups">
            {KINDS.map(([k, title]) => (
              <div key={k} className="setup-reason-group"><h4>{title}</h4>
                <ul className="setup-list">{reasons.filter((r) => r.kind === k).map((r) => <li key={r.id} className="setup-row"><span className="setup-row-name">{r.label}{!r.active && <span className="setup-pill off">Off</span>}</span><button type="button" className="btn small" onClick={() => void toggleReason(r)} aria-label={`${r.active ? 'Turn off' : 'Turn on'} ${r.label}`}>{r.active ? 'Turn off' : 'Turn on'}</button></li>)}</ul>
              </div>))}
          </div>
          <form className="setup-inline-form" aria-label="Add a reason" onSubmit={addReason}>
            <label>List<select name="kind">{KINDS.map(([k, t]) => <option key={k} value={k}>{t}</option>)}</select></label>
            <label>Reason<input name="label" required maxLength={80} placeholder="Birthday treat" /></label>
            <button className="btn primary">Add reason</button></form>
        </section>
      </>)}
    </>
  )
}
