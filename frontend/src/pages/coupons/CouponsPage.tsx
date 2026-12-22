import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { when } from '../../lib/format'
import { Table, type Column } from '../../components/ui/Table'
import { conditions, DAY_NAMES, offerText, status, toIso, toLocalBox, TYPE_NAMES, type Coupon } from './model'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
type Form = { code: string; description: string; discountType: 'PERCENT' | 'AMOUNT'; value: string; maxDiscount: string; minBill: string; validFrom: string; validTo: string; weekdays: number[]; orderTypes: string[]; total: string; perCustomer: string; perDay: string }
const blank = (): Form => ({ code: '', description: '', discountType: 'PERCENT', value: '', maxDiscount: '', minBill: '', validFrom: '', validTo: '', weekdays: [1, 2, 3, 4, 5, 6, 7], orderTypes: ['DINE_IN', 'TAKEAWAY', 'DELIVERY'], total: '', perCustomer: '', perDay: '' })
const fromCoupon = (c: Coupon): Form => ({ code: c.code, description: c.description ?? '', discountType: c.discountType, value: c.value, maxDiscount: c.maxDiscount ?? '', minBill: Number(c.minBill) > 0 ? c.minBill : '', validFrom: toLocalBox(c.validFrom), validTo: toLocalBox(c.validTo),
  weekdays: c.weekdays, orderTypes: c.orderTypes, total: c.usageLimitTotal?.toString() ?? '', perCustomer: c.usageLimitPerCustomer?.toString() ?? '', perDay: c.usageLimitPerDay?.toString() ?? '' })
const num = (v: string) => (v.trim() === '' ? null : Number(v))

/** Screen S18: coupon codes the cashier can type on a bill. Owner and manager only. */
export default function CouponsPage() {
  const [list, setList] = useState<Coupon[] | null>(null)
  const [editing, setEditing] = useState<{ id: string | null; form: Form } | null>(null)
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)

  const load = useCallback(async () => { try { setList(await api<Coupon[]>('/coupons')); setError(null) } catch (e) { setError(msg(e)) } }, [])
  useEffect(() => { void load() }, [load])

  const cols: Column<Coupon>[] = [
    { key: 'code', header: 'Code', sortValue: (c) => c.code, render: (c) => <span><strong>{c.code}</strong>{c.description && <><br /><small className="muted">{c.description}</small></>}</span> },
    { key: 'offer', header: 'Offer', render: (c) => offerText(c) },
    { key: 'cond', header: 'Conditions', render: (c) => { const cond = conditions(c); return cond.length ? cond.join(' · ') : 'Any time' } },
    { key: 'valid', header: 'Valid', render: (c) => c.validFrom || c.validTo ? [c.validFrom && 'from ' + when(c.validFrom), c.validTo && 'until ' + when(c.validTo)].filter(Boolean).join(' ') : 'Always' },
    { key: 'used', header: 'Used', numeric: true, sortValue: (c) => c.used, render: (c) => `${c.used}${c.usageLimitTotal ? ` / ${c.usageLimitTotal}` : ''}` },
    { key: 'status', header: 'Status', sortValue: (c) => status(c).label, render: (c) => { const st = status(c); return <span className={st.tone}>{st.label}</span> } },
    { key: 'act', header: '', render: (c) => <span className="row"><button className="btn small" disabled={busy} onClick={() => { setError(null); setEditing({ id: c.id, form: fromCoupon(c) }) }}>Change</button><button className="btn small" disabled={busy} onClick={() => void toggle(c)}>{c.active ? 'Switch off' : 'Switch on'}</button></span> },
  ]

  async function save(e: FormEvent) {
    e.preventDefault(); if (!editing) return
    const f = editing.form
    if (f.weekdays.length === 0) { setError('Choose at least one day.'); return }
    if (f.orderTypes.length === 0) { setError('Choose at least one kind of order.'); return }
    const body = { code: f.code.trim(), description: f.description.trim() || undefined, discountType: f.discountType, value: f.value.trim(), maxDiscount: f.discountType === 'PERCENT' && f.maxDiscount.trim() ? f.maxDiscount.trim() : undefined,
      minBill: f.minBill.trim() || undefined, validFrom: toIso(f.validFrom) ?? undefined, validTo: toIso(f.validTo) ?? undefined, weekdays: f.weekdays, orderTypes: f.orderTypes,
      usageLimitTotal: num(f.total) ?? undefined, usageLimitPerCustomer: num(f.perCustomer) ?? undefined, usageLimitPerDay: num(f.perDay) ?? undefined, outletId: editing.id ? list?.find((c) => c.id === editing.id)?.outletId ?? undefined : undefined }
    setBusy(true); setError(null)
    try {
      await api(editing.id ? '/coupons/' + editing.id : '/coupons', { method: editing.id ? 'PUT' : 'POST', body: JSON.stringify(body) })
      setEditing(null); await load()
    } catch (x) { setError(msg(x)) } finally { setBusy(false) }
  }
  async function toggle(c: Coupon) {
    setBusy(true); setError(null)
    try { await api(`/coupons/${c.id}/active`, { method: 'POST', body: JSON.stringify({ active: !c.active }) }); await load() } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  const set = (patch: Partial<Form>) => setEditing((s) => (s ? { ...s, form: { ...s.form, ...patch } } : s))
  const flip = <T,>(arr: T[], v: T) => (arr.includes(v) ? arr.filter((x) => x !== v) : [...arr, v])

  return (
    <section className="panel stack" aria-label="Coupons">
      <div className="row between"><h2>Coupons</h2>{!editing && <button className="btn primary" onClick={() => { setError(null); setEditing({ id: null, form: blank() }) }}>New coupon</button>}</div>
      <p className="muted">A coupon is a code the cashier types on the bill. It takes the discount off the items; a bill can have a coupon or a manual discount, not both.</p>
      {error && <div role="alert" className="alert">{error}</div>}
      {editing && (
        <form className="stack" onSubmit={save} aria-label={editing.id ? 'Change coupon' : 'New coupon'}>
          <div className="row wrap">
            <label>Code<input value={editing.form.code} onChange={(e) => set({ code: e.target.value.replace(/[^A-Za-z0-9_-]/g, '').slice(0, 24) })} disabled={editing.id !== null} required minLength={3} maxLength={24} /></label>
            <label>Note for you (optional)<input value={editing.form.description} onChange={(e) => set({ description: e.target.value })} maxLength={200} /></label>
          </div>
          <div className="row wrap">
            <label>Type<select value={editing.form.discountType} onChange={(e) => set({ discountType: e.target.value as 'PERCENT' | 'AMOUNT' })}><option value="PERCENT">Percent off</option><option value="AMOUNT">Rupees off</option></select></label>
            <label>{editing.form.discountType === 'PERCENT' ? 'Percent' : 'Rupees'}<input value={editing.form.value} onChange={(e) => set({ value: e.target.value })} inputMode="decimal" required /></label>
            {editing.form.discountType === 'PERCENT' && <label>Most it can take off (₹, optional)<input value={editing.form.maxDiscount} onChange={(e) => set({ maxDiscount: e.target.value })} inputMode="decimal" /></label>}
            <label>Bill must be at least (₹, optional)<input value={editing.form.minBill} onChange={(e) => set({ minBill: e.target.value })} inputMode="decimal" /></label>
          </div>
          <div className="row wrap">
            <label>Starts (optional)<input type="datetime-local" value={editing.form.validFrom} onChange={(e) => set({ validFrom: e.target.value })} /></label>
            <label>Ends (optional)<input type="datetime-local" value={editing.form.validTo} onChange={(e) => set({ validTo: e.target.value })} /></label>
          </div>
          <fieldset className="row wrap"><legend>Days</legend>{DAY_NAMES.map((n, i) => <label key={n} className="row"><input type="checkbox" checked={editing.form.weekdays.includes(i + 1)} onChange={() => set({ weekdays: flip(editing.form.weekdays, i + 1).sort() })} />{n}</label>)}</fieldset>
          <fieldset className="row wrap"><legend>Kinds of order</legend>{Object.entries(TYPE_NAMES).map(([k, n]) => <label key={k} className="row"><input type="checkbox" checked={editing.form.orderTypes.includes(k)} onChange={() => set({ orderTypes: flip(editing.form.orderTypes, k) })} />{n}</label>)}</fieldset>
          <div className="row wrap">
            <label>Uses in all (optional)<input value={editing.form.total} onChange={(e) => set({ total: e.target.value.replace(/\D/g, '') })} inputMode="numeric" /></label>
            <label>Uses per day (optional)<input value={editing.form.perDay} onChange={(e) => set({ perDay: e.target.value.replace(/\D/g, '') })} inputMode="numeric" /></label>
            <label>Uses per guest (optional)<input value={editing.form.perCustomer} onChange={(e) => set({ perCustomer: e.target.value.replace(/\D/g, '') })} inputMode="numeric" /></label>
          </div>
          {editing.form.perCustomer && <p className="muted">A per-guest limit needs the guest's phone number on the bill.</p>}
          <div className="row"><button className="btn primary" disabled={busy}>{busy ? 'Saving…' : 'Save coupon'}</button><button type="button" className="btn" onClick={() => { setEditing(null); setError(null) }}>Cancel</button></div>
        </form>)}
      {list === null ? (error ? <button className="btn" onClick={() => void load()}>Retry</button> : <p role="status">Loading…</p>)
        : list.length === 0 ? <p>No coupons yet. Make one to offer a code at the counter.</p>
        : <Table columns={cols} rows={list} rowKey={(c) => c.id} pageSize={10} emptyMessage="No coupons yet" />}
    </section>
  )
}
