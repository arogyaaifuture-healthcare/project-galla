import { PasswordInput } from '../components/ui/PasswordInput'
import { useCallback, useEffect, useState } from 'react'
import Logo from '../components/brand/Logo'
import { api, ApiError } from '../lib/api'
import { day, rupees, when } from '../lib/format'
import Qr from '../ui/Qr'
import type { Schemas } from '../lib/types'
import Invoices from './platform/Invoices'
import Tickets from './platform/Tickets'
import Feedback from './platform/Feedback'
import Onboard from './platform/Onboard'
import MailLog from './platform/MailLog'
import RestaurantDetail from './platform/RestaurantDetail'
type Claim = { id: string; status: string; utr: string; createdAt: string; restaurant: string; invoiceNumber: string; amount: string; cycle: string }
type Plan = { id: string; code?: string; name: string; priceMonthly: string; priceQuarterly?: string; priceYearly: string; trialDays: number; maxUsers: number; maxOutlets: number; active: boolean; features?: Record<string, boolean>; roleLimits?: Record<string, number> }
const FEATURES: [string, string][] = [['inventory', 'Inventory'], ['delivery', 'Delivery'], ['ai_summary', 'AI summary'], ['whatsapp_bills', 'WhatsApp bills'], ['exports', 'Exports'], ['online_orders', 'Online orders'], ['gateway_payments', 'Gateway payments'], ['data_requests', 'Data requests']]
const ROLES = ['MANAGER', 'CASHIER', 'CAPTAIN', 'KITCHEN', 'RIDER', 'INVENTORY', 'ACCOUNTANT']
type Restaurant = { tenantId: string; tenantStatus?: string; name: string; email: string; plan: string | null; effectiveStatus?: string; trialEndsAt: string | null; periodEnd: string | null }
type Tab = 'overview' | 'payments' | 'invoices' | 'settings' | 'plans' | 'restaurants' | 'tickets' | 'feedback' | 'support' | 'team' | 'emails' | 'security'
const SUPPORT_TABS: Tab[] = ['tickets', 'feedback', 'support', 'security']
const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong.')

export default function PlatformConsole({ onLogout }: { onLogout: () => void }) {
  const [tab, setTab] = useState<Tab>('payments'); const [role, setRole] = useState<string | null>(null)
  const [visitedTabs, setVisitedTabs] = useState<Set<Tab>>(() => new Set(['payments']))
  useEffect(() => { api<{ role?: string }>('/platform/me').then((m) => { setRole(m?.role ?? null); if (m?.role === 'SUPPORT') setTab('tickets') }).catch(() => undefined) }, [])
  const tabs = (['overview', 'payments', 'invoices', 'restaurants', 'plans', 'settings', 'tickets', 'feedback', 'support', 'team', 'emails', 'security'] as Tab[]).filter((t) => role !== 'SUPPORT' || SUPPORT_TABS.includes(t))
  const selectTab = (next: Tab) => {
    setTab(next)
    setVisitedTabs((visited) => new Set(visited).add(next))
  }
  return (
    <main className="app platform">
      <header className="bar"><span className="inline"><Logo size={30} /><span className="badge">PLATFORM</span></span><button className="btn" onClick={onLogout}>Sign out</button></header>
      <nav className="tabs" aria-label="Platform sections">
        {tabs.map((t) => <button key={t} className={tab === t ? 'on' : ''} onClick={() => selectTab(t)}>{t[0].toUpperCase() + t.slice(1)}</button>)}
      </nav>
      {visitedTabs.has('overview') && <div hidden={tab !== 'overview'}><Overview active={tab === 'overview'} /></div>}
      {visitedTabs.has('payments') && <div hidden={tab !== 'payments'}><Payments active={tab === 'payments'} /></div>}
      {tab === 'invoices' && <Invoices />}{tab === 'tickets' && <Tickets />}{tab === 'feedback' && <Feedback />}{tab === 'settings' && <Settings />}{tab === 'plans' && <Plans />}{tab === 'restaurants' && <Restaurants />}{tab === 'support' && <Support />}{tab === 'team' && <Team />}{tab === 'emails' && <MailLog />}{tab === 'security' && <Security />}
    </main>)
}

function Payments({ active }: { active: boolean }) {
  const [rows, setRows] = useState<Claim[] | null>(null); const [error, setError] = useState<string | null>(null)
  const load = useCallback(() => { api<Claim[]>('/platform/claims?status=PENDING').then((r) => { setRows(r); setError(null) }).catch((e) => setError(msg(e))) }, [])
  useEffect(() => { if (active) load() }, [active, load])
  async function confirm(c: Claim) { if (!window.confirm(`Confirm ${rupees(c.amount)} from ${c.restaurant}? Only confirm if the money is in your account.`)) return
    try { await api(`/platform/claims/${c.id}/confirm`, { method: 'POST' }); load() } catch (e) { setError(msg(e)) } }
  async function reject(c: Claim) { const reason = window.prompt('Reason for rejecting (the restaurant will not see this yet):'); if (!reason) return
    try { await api(`/platform/claims/${c.id}/reject`, { method: 'POST', body: JSON.stringify({ reason }) }); load() } catch (e) { setError(msg(e)) } }
  return (
    <section className="panel"><h2>Payments waiting for you</h2>
      {error && <div role="alert" className="alert">{error}</div>}
      {!rows && !error && <p role="status">Loading…</p>}
      {rows?.length === 0 && <p className="muted">No payments waiting.</p>}
      {rows && rows.length > 0 && (
        <table className="tbl"><thead><tr><th>Restaurant</th><th>Invoice</th><th>Amount</th><th>UTR</th><th>Submitted</th><th /></tr></thead>
          <tbody>{rows.map((c) => <tr key={c.id}><td>{c.restaurant}</td><td>{c.invoiceNumber}</td><td>{rupees(c.amount)}</td><td>{c.utr}</td><td>{when(c.createdAt)}</td>
            <td className="actions"><button className="btn primary" onClick={() => void confirm(c)}>Confirm</button><button className="btn" onClick={() => void reject(c)}>Reject</button></td></tr>)}</tbody></table>)}
      <p className="muted">Check your bank/UPI app for the credit (amount and UTR) before confirming.</p>
    </section>)
}

function Settings() {
  const [s, setS] = useState<Record<string, string> | null>(null); const [note, setNote] = useState<{ ok: boolean; text: string } | null>(null)
  useEffect(() => { api<Record<string, string>>('/platform/settings').then(setS).catch((e) => setNote({ ok: false, text: msg(e) })) }, [])
  if (!s) return note ? <div role="alert" className="alert">{note.text}</div> : <p role="status">Loading…</p>
  const set = (k: string, v: string) => setS({ ...s, [k]: v })
  async function save(e: React.FormEvent) {
    e.preventDefault()
    try { const body = Object.fromEntries(['upi_vpa', 'upi_payee_name', 'expired_access_mode', 'default_grace_days', 'invoice_tax_percent', 'registration_requires_approval'].map((k) => [k, s![k] ?? '']))
      setS(await api<Record<string, string>>('/platform/settings', { method: 'PUT', body: JSON.stringify(body) })); setNote({ ok: true, text: 'Saved.' }) }
    catch (err) { setNote({ ok: false, text: msg(err) }) }
  }
  return (
    <form className="panel stack" onSubmit={save}><h2>Payment settings</h2>
      {note && <div role={note.ok ? 'status' : 'alert'} className={note.ok ? 'ok' : 'alert'}>{note.text}</div>}
      <label>Your UPI ID (restaurants pay to this)<input value={s.upi_vpa ?? ''} onChange={(e) => set('upi_vpa', e.target.value)} placeholder="name@bank" /></label>
      <label>Name shown in the UPI app<input value={s.upi_payee_name ?? ''} onChange={(e) => set('upi_payee_name', e.target.value)} maxLength={60} /></label>
      <label>After the trial ends<select value={s.expired_access_mode ?? 'LOCKED'} onChange={(e) => set('expired_access_mode', e.target.value)}>
        <option value="LOCKED">Lock everything until they pay</option><option value="READ_ONLY">Let them view data, but not add anything</option></select></label>
      <label>Grace days after the trial or period ends<input inputMode="numeric" value={s.default_grace_days ?? ''} onChange={(e) => set('default_grace_days', e.target.value)} /></label>
      <label>Tax % on your invoices (0 if none)<input inputMode="decimal" value={s.invoice_tax_percent ?? ''} onChange={(e) => set('invoice_tax_percent', e.target.value)} /></label>
      <label className="check"><input type="checkbox" checked={(s.registration_requires_approval ?? 'true') === 'true'} onChange={(e) => set('registration_requires_approval', e.target.checked ? 'true' : 'false')} /> New restaurants must be approved by me before they can sign in</label>
      <button className="btn primary">Save</button>
    </form>)
}

function Plans() {
  const [plans, setPlans] = useState<Plan[] | null>(null); const [note, setNote] = useState<string | null>(null)
  useEffect(() => { api<Plan[]>('/platform/plans').then(setPlans).catch((e) => setNote(msg(e))) }, [])
  async function save(e: React.FormEvent<HTMLFormElement>, p: Plan) {
    e.preventDefault(); const f = new FormData(e.currentTarget)
    try { const u = await api<Plan>(`/platform/plans/${p.id}`, { method: 'PATCH', body: JSON.stringify({ priceMonthly: f.get('m'), priceQuarterly: f.get('q'), priceYearly: f.get('y'), trialDays: Number(f.get('t')), features: Object.fromEntries(FEATURES.map(([k]) => [k, f.get('f_' + k) === 'on'])), roleLimits: Object.fromEntries(ROLES.filter((r) => String(f.get('r_' + r) ?? '').trim() !== '').map((r) => [r, Number(f.get('r_' + r))])) }) })
      setPlans((ps) => ps!.map((x) => (x.id === u.id ? u : x))); setNote(`${u.name} saved.`) } catch (err) { setNote(msg(err)) }
  }
  async function remove(p: Plan) {
    if (!window.confirm(`Delete the plan "${p.name}"? This cannot be undone.`)) return
    try { await api(`/platform/plans/${p.id}`, { method: 'DELETE' }); setPlans((ps) => ps!.filter((x) => x.id !== p.id)); setNote(`${p.name} deleted.`) } catch (err) { setNote(msg(err)) }
  }
  async function create(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); const form = e.currentTarget
    const body: Schemas['PlanCreate'] & { priceQuarterly?: string } = { code: String(f.get('code')), name: String(f.get('name')), priceMonthly: String(f.get('m')), priceQuarterly: String(f.get('q') ?? ''), priceYearly: String(f.get('y')), trialDays: Number(f.get('t')), maxUsers: Number(f.get('u')), maxOutlets: Number(f.get('o')) }
    try { const u = await api<Plan>('/platform/plans', { method: 'POST', body: JSON.stringify(body) })
      setPlans((ps) => [...(ps ?? []), u]); setNote(`${u.name} added.`); form.reset() } catch (err) { setNote(msg(err)) }
  }
  if (!plans) return note ? <div role="alert" className="alert">{note}</div> : <p role="status">Loading…</p>
  return (
    <section className="panel stack"><h2>Plans</h2>{note && <div role="status" className="ok">{note}</div>}
      {plans.map((p) => (
        <form key={p.id} className="stack plan-card" aria-label={'Edit plan ' + p.name} onSubmit={(e) => void save(e, p)}><strong>{p.name}</strong>
          <div className="inline"><label>Monthly ₹<input name="m" defaultValue={p.priceMonthly} inputMode="decimal" /></label>
            <label>Quarterly ₹<input name="q" defaultValue={p.priceQuarterly} inputMode="decimal" /></label>
            <label>Yearly ₹<input name="y" defaultValue={p.priceYearly} inputMode="decimal" /></label>
            <label>Trial days<input name="t" defaultValue={p.trialDays} inputMode="numeric" /></label></div>
          <fieldset><legend>Features in this plan</legend><div className="inline">{FEATURES.map(([k, label]) => <label key={k} className="check"><input type="checkbox" name={'f_' + k} defaultChecked={!!p.features?.[k]} /> {label}</label>)}</div></fieldset>
          <fieldset><legend>Most users per role (blank = no limit)</legend><div className="inline">{ROLES.map((r) => <label key={r}>{r[0] + r.slice(1).toLowerCase()}<input name={'r_' + r} inputMode="numeric" defaultValue={p.roleLimits?.[r] ?? ''} /></label>)}</div></fieldset>
          <div className="row wrap"><button className="btn primary">Save</button>
            {p.code !== 'STANDARD' && <button type="button" className="btn danger" aria-label={'Delete plan ' + p.name} onClick={() => void remove(p)}>Delete plan</button>}</div></form>))}
      <form className="stack" aria-label="Add a plan" onSubmit={(e) => void create(e)}>
        <h3>Add a plan</h3>
        <label>Code (letters, numbers, _)<input name="code" required pattern="[A-Za-z0-9_]{2,30}" /></label>
        <label>Name<input name="name" required maxLength={80} /></label>
        <label>Monthly ₹<input name="m" required inputMode="decimal" /></label>
        <label>Quarterly ₹ (0 = not offered)<input name="q" defaultValue="0" inputMode="decimal" /></label>
        <label>Yearly ₹<input name="y" required inputMode="decimal" /></label>
        <label>Trial days<input name="t" required defaultValue="30" inputMode="numeric" /></label>
        <label>Max users<input name="u" required defaultValue="10" inputMode="numeric" /></label>
        <label>Max outlets<input name="o" required defaultValue="1" inputMode="numeric" /></label>
        <button className="btn primary">Add plan</button>
      </form>
      <p className="muted">A price of 0 means “not set”: restaurants cannot pay until you set real prices.</p>
    </section>)
}

type Dash = { restaurantsByStatus: Record<string, number>; suspendedByAdmin: number; pendingApproval?: number; pendingPayments: number; collectedThisMonth: string; estimatedMrr?: Record<string, number | string>; trialsEnding?: { tenantId: string; name: string; trialEndsAt: string }[]; overdueInvoices?: { id: string; number: string; restaurant: string; total: string; dueAt: string }[]; openTickets?: number; averageRating30d?: number | null }
const STATUS_LABEL: Record<string, string> = { TRIALING: 'On free trial', ACTIVE: 'Paying', PAST_DUE: 'Overdue (grace)', SUSPENDED: 'Locked (unpaid)', CANCELLED: 'Cancelled', NO_SUBSCRIPTION: 'No plan' }
function Overview({ active }: { active: boolean }) {
  const [d, setD] = useState<Dash | null>(null); const [error, setError] = useState<string | null>(null)
  const load = useCallback(() => { api<Dash>('/platform/dashboard').then((data) => { setD(data); setError(null) }).catch((e) => setError(msg(e))) }, [])
  useEffect(() => { if (active) load() }, [active, load])
  if (error && !d) return <div role="alert" className="alert">{error}</div>
  if (!d) return <p role="status">Loading…</p>
  const mrr = Object.entries(d.estimatedMrr ?? {}).map(([c, v]) => (c === 'INR' ? rupees(String(v)) : `${v} ${c}`)).join(' · ') || rupees('0')
  return (
    <section className="panel stack">{error && <div role="alert" className="alert">{error}</div>}<h2>Overview</h2>
      {(d.pendingApproval ?? 0) > 0 && <p role="status" className="alert"><strong>{d.pendingApproval}</strong> restaurant{d.pendingApproval === 1 ? ' is' : 's are'} waiting for your approval. Open Restaurants and choose “Waiting for approval”.</p>}
      <p><strong>{d.pendingPayments}</strong> payment{d.pendingPayments === 1 ? '' : 's'} waiting for you · <strong>{rupees(d.collectedThisMonth)}</strong> collected this month</p>
      <p>Monthly recurring revenue: <strong>{mrr}</strong> · Open tickets: <strong>{d.openTickets ?? 0}</strong> · Average rating (30 days): <strong>{d.averageRating30d != null ? d.averageRating30d.toFixed(1) : '—'}</strong></p>
      <table className="tbl"><tbody>
        {Object.entries(d.restaurantsByStatus).map(([k, v]) => <tr key={k}><td>{STATUS_LABEL[k] ?? k}</td><td>{v}</td></tr>)}
        <tr><td>Suspended by you</td><td>{d.suspendedByAdmin}</td></tr></tbody></table>
      <h3>Trials ending within 7 days</h3>
      {(d.trialsEnding ?? []).length === 0 ? <p className="muted">None.</p> : <ul>{d.trialsEnding!.map((t) => <li key={t.tenantId}>{t.name} — {day(t.trialEndsAt)}</li>)}</ul>}
      <h3>Overdue invoices</h3>
      {(d.overdueInvoices ?? []).length === 0 ? <p className="muted">None.</p> : <ul>{d.overdueInvoices!.map((i) => <li key={i.id}>{i.restaurant} — {i.number} — {rupees(i.total)} (due {day(i.dueAt)})</li>)}</ul>}
    </section>)
}

const RSTATUS = ['', 'PENDING_APPROVAL', 'TRIALING', 'ACTIVE', 'PAST_DUE', 'SUSPENDED', 'CANCELLED', 'SUSPENDED_BY_ADMIN']
function Restaurants() {
  const [rows, setRows] = useState<Restaurant[] | null>(null); const [error, setError] = useState<string | null>(null)
  const [q, setQ] = useState(''); const [status, setStatus] = useState(''); const [adding, setAdding] = useState(false); const [detail, setDetail] = useState<string | null>(null)
  const [deciding, setDeciding] = useState<{ r: Restaurant; kind: 'approve' | 'reject' } | null>(null)
  const load = useCallback(() => { const p = new URLSearchParams(); if (q.trim()) p.set('q', q.trim()); if (status) p.set('status', status)
    return api<Restaurant[]>('/platform/tenants' + (p.size ? '?' + p : '')).then((r) => { setRows(r); setError(null) }).catch((e) => setError(msg(e))) }, [q, status])
  useEffect(() => { const t = setTimeout(() => void load(), 250); return () => clearTimeout(t) }, [load])
  if (detail) return <RestaurantDetail id={detail} onBack={() => { setDetail(null); void load() }} />
  if (adding) return <Onboard onDone={() => { setAdding(false); void load() }} onCancel={() => setAdding(false)} />
  return (
    <section className="panel stack">{error && <div role="alert" className="alert">{error}</div>}<h2>Restaurants{rows ? ` (${rows.length})` : ''}</h2>
      <div className="inline">
        <label>Search<input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="name or email" /></label>
        <label>Status<select value={status} onChange={(e) => setStatus(e.target.value)}>{RSTATUS.map((s) => <option key={s} value={s}>{s === '' ? 'All' : s === 'SUSPENDED_BY_ADMIN' ? 'Suspended by you' : s === 'PENDING_APPROVAL' ? 'Waiting for approval' : STATUS_LABEL[s] ?? s}</option>)}</select></label>
        <button className="btn primary" onClick={() => setAdding(true)}>Onboard restaurant</button>
      </div>
      {!rows ? <p role="status">Loading…</p> : rows.length === 0 ? <p className="muted">No restaurants found.</p> : (
        <table className="tbl"><thead><tr><th>Name</th><th>Email</th><th>Plan</th><th>Status</th><th>Ends</th><th /></tr></thead>
          <tbody>{rows.map((r) => <tr key={r.tenantId}><td>{r.name}</td><td>{r.email}</td><td>{r.plan ?? '—'}</td><td>{r.tenantStatus === 'SUSPENDED' ? 'Suspended' : r.tenantStatus === 'PENDING_APPROVAL' ? 'Waiting for approval' : r.tenantStatus === 'REJECTED' ? 'Rejected' : STATUS_LABEL[r.effectiveStatus ?? ''] ?? r.effectiveStatus ?? '—'}</td><td>{day(r.effectiveStatus === 'TRIALING' ? r.trialEndsAt : r.periodEnd)}</td>
            <td className="actions">{(r.tenantStatus === 'PENDING_APPROVAL' || r.tenantStatus === 'REJECTED') ? <>
              <button className="btn primary" aria-label={`Approve ${r.name}`} onClick={() => setDeciding({ r, kind: 'approve' })}>Approve</button>
              {r.tenantStatus === 'PENDING_APPROVAL' && <button className="btn" aria-label={`Reject ${r.name}`} onClick={() => setDeciding({ r, kind: 'reject' })}>Reject</button>}</>
              : <button className="btn" onClick={() => setDetail(r.tenantId)}>Manage</button>}</td></tr>)}</tbody></table>)}
      {deciding && <Decision d={deciding} onClose={() => setDeciding(null)} onDone={() => { setDeciding(null); void load() }} />}
    </section>)
}

/** Approve (with or without the free trial) or reject a restaurant that registered itself. */
function Decision({ d, onClose, onDone }: { d: { r: Restaurant; kind: 'approve' | 'reject' }; onClose: () => void; onDone: () => void }) {
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); setBusy(true); setError(null)
    try {
      if (d.kind === 'approve') await api(`/platform/tenants/${d.r.tenantId}/approve`, { method: 'POST', body: JSON.stringify({ startTrial: f.get('trial') === 'on', note: String(f.get('note') ?? '') }) })
      else await api(`/platform/tenants/${d.r.tenantId}/reject`, { method: 'POST', body: JSON.stringify({ reason: String(f.get('reason') ?? '') }) })
      onDone()
    } catch (err) { setError(msg(err)) } finally { setBusy(false) }
  }
  return (
    <form className="panel stack" onSubmit={(e) => void submit(e)} aria-label={d.kind === 'approve' ? `Approve ${d.r.name}` : `Reject ${d.r.name}`}>
      <h3>{d.kind === 'approve' ? 'Approve' : 'Reject'} {d.r.name}</h3>
      {error && <div role="alert" className="alert">{error}</div>}
      {d.kind === 'approve' ? (<>
        <label className="check"><input type="checkbox" name="trial" defaultChecked /> Give the free trial (untick to ask for payment first)</label>
        <label>Note for your records (optional)<input name="note" maxLength={300} /></label></>)
        : <label>Reason (the restaurant will see this)<input name="reason" required minLength={3} maxLength={300} /></label>}
      <div className="inline"><button className="btn primary" disabled={busy}>{busy ? 'Please wait…' : d.kind === 'approve' ? 'Approve and email them' : 'Reject and email them'}</button>
        <button type="button" className="btn" onClick={onClose}>Cancel</button></div>
    </form>)
}

type TwoFa = { enabled: boolean; available: boolean }
function Security() {
  const [st, setSt] = useState<TwoFa | null>(null); const [error, setError] = useState<string | null>(null)
  const [setup, setSetup] = useState<{ secret: string; otpauthUri: string } | null>(null); const [codes, setCodes] = useState<string[] | null>(null)
  const load = useCallback(() => api<TwoFa>('/platform/2fa').then(setSt).catch((e) => setError(msg(e))), [])
  useEffect(() => { void load() }, [load])
  async function start() { setError(null); try { setSetup(await api('/platform/2fa/setup', { method: 'POST' })) } catch (e) { setError(msg(e)) } }
  async function enable(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); setError(null)
    try { const r = await api<{ recoveryCodes: string[] }>('/platform/2fa/enable', { method: 'POST', body: JSON.stringify({ code: f.get('code') }) }); setCodes(r.recoveryCodes); setSetup(null); await load() } catch (err) { setError(msg(err)) }
  }
  async function disable(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); setError(null)
    try { await api('/platform/2fa/disable', { method: 'POST', body: JSON.stringify({ password: String(f.get('password') ?? '') || undefined, code: f.get('code') }) }); setCodes(null); await load() } catch (err) { setError(msg(err)) }
  }
  if (!st) return error ? <div role="alert" className="alert">{error}</div> : <p role="status">Loading…</p>
  return (
    <section className="panel stack"><h2>Security</h2>
      {error && <div role="alert" className="alert">{error}</div>}
      {codes && (<div role="status" className="banner warn"><strong>Save these recovery codes now.</strong> Each works once if you lose your phone. They are not shown again.
        <pre className="codes">{codes.join('\n')}</pre></div>)}
      <p>Two-factor sign-in: <strong>{st.enabled ? 'On' : 'Off'}</strong></p>
      {!st.available && <p className="alert" role="status">This server has no two-factor key configured (GALLA_TOTP_KEY), so it cannot be turned on yet.</p>}
      {!st.enabled && st.available && !setup && <button className="btn primary" onClick={() => void start()}>Turn on two-factor sign-in</button>}
      {setup && (
        <form className="stack center" onSubmit={enable} aria-label="Confirm two-factor setup">
          <p>Scan this with Google Authenticator, Authy or 1Password, then type the 6-digit code it shows.</p>
          <Qr value={setup.otpauthUri} label="Authenticator setup QR code" />
          <p className="muted">Can’t scan? Enter this key by hand: <code>{setup.secret}</code></p>
          <label>6-digit code<input name="code" inputMode="numeric" autoComplete="one-time-code" required maxLength={7} /></label>
          <button className="btn primary">Confirm and turn on</button>
        </form>)}
      {st.enabled && (
        <form className="stack" onSubmit={disable} aria-label="Turn off two-factor">
          <h3>Turn off</h3>
          <label>Password (leave empty if you sign in with email codes)<PasswordInput name="password"  autoComplete="current-password" /></label>
          <label>Current code<input name="code" inputMode="text" autoComplete="one-time-code" required /></label>
          <button className="btn">Turn off two-factor sign-in</button>
        </form>)}
    </section>)
}

type Allowing = { tenantId: string; restaurant: string; expiresAt: string }
type SupportView = { subscription: { status: string; planName: string }; outlets: { name: string }[]; staff: { id: string; name: string; email: string; role: string; status: string }[]; activity: { action: string; createdAt?: string; at?: string }[] }
function Support() {
  const [list, setList] = useState<Allowing[] | null>(null); const [view, setView] = useState<{ name: string; data: SupportView } | null>(null); const [error, setError] = useState<string | null>(null)
  useEffect(() => { api<Allowing[]>('/platform/support/tenants').then(setList).catch((e) => setError(msg(e))) }, [])
  async function open(a: Allowing) { setError(null); try { setView({ name: a.restaurant, data: await api<SupportView>('/platform/support/tenants/' + a.tenantId) }) } catch (e) { setError(msg(e)) } }
  if (!list) return error ? <div role="alert" className="alert">{error}</div> : <p role="status">Loading…</p>
  return (
    <section className="panel stack"><h2>Support</h2>{error && <div role="alert" className="alert">{error}</div>}
      <p className="muted">Restaurants that have allowed support access right now. You can only look; every look is recorded in their activity log.</p>
      {list.length === 0 ? <p>No restaurant has allowed access.</p> : <ul>{list.map((a) => <li key={a.tenantId}><strong>{a.restaurant}</strong> until {when(a.expiresAt)} <button className="btn" onClick={() => void open(a)}>View</button></li>)}</ul>}
      {view && (<article className="panel stack" aria-label={'Support view of ' + view.name}><h3>{view.name}</h3>
        <p>Plan: {view.data.subscription.planName} · Status: {view.data.subscription.status} · Outlets: {view.data.outlets.map((o) => o.name).join(', ') || '—'}</p>
        <table className="tbl"><thead><tr><th>Staff</th><th>Role</th><th>Status</th></tr></thead><tbody>{view.data.staff.map((s) => <tr key={s.id}><td>{s.name}<div className="muted">{s.email}</div></td><td>{s.role}</td><td>{s.status}</td></tr>)}</tbody></table>
        <h4>Recent activity</h4><ul>{view.data.activity.slice(0, 20).map((a, i) => <li key={i}>{a.action}</li>)}</ul></article>)}
    </section>)
}

type Staff = { id: string; email: string; name: string; role: string; status: string; twoFactor: boolean }
function Team() {
  const [rows, setRows] = useState<Staff[] | null>(null); const [error, setError] = useState<string | null>(null)
  const load = useCallback(() => api<Staff[]>('/platform/users').then(setRows).catch((e) => setError(msg(e))), [])
  useEffect(() => { void load() }, [load])
  async function add(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); const form = e.currentTarget; setError(null)
    try { await api('/platform/users', { method: 'POST', body: JSON.stringify({ email: f.get('email'), name: f.get('name'), role: f.get('role'), password: f.get('password') }) }); form.reset(); await load() } catch (err) { setError(msg(err)) }
  }
  async function toggle(s: Staff) { setError(null); try { await api('/platform/users/' + s.id, { method: 'PATCH', body: JSON.stringify({ active: s.status !== 'ACTIVE' }) }); await load() } catch (err) { setError(msg(err)) } }
  if (!rows) return error ? <div role="alert" className="alert">{error}</div> : <p role="status">Loading…</p>
  return (
    <section className="panel stack"><h2>Galla team</h2>{error && <div role="alert" className="alert">{error}</div>}
      <form className="stack" onSubmit={add} aria-label="Add a team member"><h3>Add a team member</h3>
        <label>Name<input name="name" required /></label><label>Email<input name="email" type="email" required /></label>
        <label>Role<select name="role" defaultValue="SUPPORT"><option value="SUPPORT">Support (view only)</option><option value="SUPER_ADMIN">Super admin</option></select></label>
        <label>Temporary password (12+ characters)<PasswordInput name="password"  required minLength={12} autoComplete="new-password" /></label>
        <button className="btn primary">Add</button></form>
      <table className="tbl"><thead><tr><th>Name</th><th>Role</th><th>2FA</th><th>Status</th><th /></tr></thead><tbody>
        {rows.map((s) => <tr key={s.id}><td>{s.name}<div className="muted">{s.email}</div></td><td>{s.role === 'SUPPORT' ? 'Support' : 'Super admin'}</td><td>{s.twoFactor ? 'On' : 'Off'}</td><td>{s.status === 'ACTIVE' ? 'Active' : 'Disabled'}</td>
          <td><button className="btn" onClick={() => void toggle(s)}>{s.status === 'ACTIVE' ? 'Disable' : 'Enable'}</button></td></tr>)}</tbody></table>
    </section>)
}
