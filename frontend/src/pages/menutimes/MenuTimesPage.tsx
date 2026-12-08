import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { DAYS } from '../pricing/model'
import type { MenuTime } from './model'
import '../pricing/pricing.css'
import './menutimes.css'

type Named = { id: string; name: string }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')
type Draft = { name: string; days: number[]; start: string; end: string; categories: string[]; active: boolean }
const blank = (): Draft => ({ name: '', days: [1, 2, 3, 4, 5, 6, 7], start: '07:00', end: '11:30', categories: [], active: true })
const draftOf = (m: MenuTime): Draft => ({ name: m.name, days: [...m.weekdays], start: m.startTime, end: m.endTime, categories: [...m.categoryIds], active: m.active })
const toBody = (d: Draft) => ({ name: d.name.trim(), weekdays: d.days, startTime: d.start, endTime: d.end, categoryIds: d.categories, active: d.active })
const toggle = <T,>(list: T[], v: T) => (list.includes(v) ? list.filter((x) => x !== v) : [...list, v])

/** Menu times: breakfast, lunch and dinner. A category inside a switched-on menu time is served only during it; a category in none is served all day. */
export default function MenuTimesPage() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [times, setTimes] = useState<MenuTime[] | null>(null)
  const [cats, setCats] = useState<Named[]>([])
  const [draft, setDraft] = useState<Draft>(blank)
  const [editing, setEditing] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [ok, setOk] = useState<string | null>(null)
  const load = useCallback(async (o: string) => { setTimes(await api<MenuTime[]>('/menu-times?outletId=' + o)) }, [])
  useEffect(() => {
    api<{ id: string }[]>('/outlets').then(async (l) => {
      const o = l[0]?.id; if (!o) return
      setOutlet(o); setCats(await api<Named[]>('/menu/categories?outletId=' + o)); await load(o)
    }).catch((e) => setError(msg(e)))
  }, [load])

  const set = (p: Partial<Draft>) => setDraft((d) => ({ ...d, ...p }))
  async function run(fn: () => Promise<unknown>, done: string) {
    if (!outlet) return false
    setBusy(true); setError(null); setOk(null)
    try { await fn(); setOk(done); await load(outlet); return true } catch (e) { setError(msg(e)); return false } finally { setBusy(false) }
  }
  async function save(e: FormEvent) {
    e.preventDefault()
    if (draft.days.length === 0) { setError('Choose at least one day.'); return }
    if (draft.categories.length === 0) { setError('Choose at least one category.'); return }
    const saved = await run(() => editing
      ? api('/menu-times/' + editing, { method: 'PUT', body: JSON.stringify(toBody(draft)) })
      : api('/menu-times?outletId=' + outlet, { method: 'POST', body: JSON.stringify(toBody(draft)) }), editing ? 'Menu time changed.' : 'Menu time added.')
    if (saved) { setDraft(blank()); setEditing(null) }
  }
  function edit(m: MenuTime) { setEditing(m.id); setOk(null); setError(null); setDraft(draftOf(m)) }
  const switchTime = (m: MenuTime) => run(() => api('/menu-times/' + m.id, { method: 'PUT', body: JSON.stringify(toBody({ ...draftOf(m), active: !m.active })) }), m.active ? 'Menu time switched off. Its categories are served all day again unless another menu time covers them.' : 'Menu time switched on.')
  const remove = (m: MenuTime) => { if (window.confirm(`Delete the menu time "${m.name}"? Its categories are served all day again unless another menu time covers them.`)) void run(() => api('/menu-times/' + m.id, { method: 'DELETE' }), 'Menu time deleted.') }

  return (
    <div className="workspace-page price-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">🕒</span>
        <div><p className="workspace-eyebrow">BREAKFAST · LUNCH · DINNER</p><h2>Menu times</h2><p>Serve a part of your menu only at certain times. Outside those times the order screen greys it out and it cannot be added to an order.</p></div></header>
      {error && <div role="alert" className="alert">{error}</div>}
      {ok && <p role="status">{ok}</p>}
      <section className="panel stack" aria-label="Menu times list">
        <h3>Your menu times</h3>
        {!times && !error && <p role="status">Loading…</p>}
        {times && times.length === 0 && <p className="muted">No menu times yet, so the whole menu is served all day. Add one below, for example Breakfast from 07:00 to 11:30.</p>}
        {times && times.length > 0 && <ul className="price-list">{times.map((m) => (
          <li key={m.id} className={'price-rule' + (m.activeNow ? ' now' : '')}>
            <div className="price-rule-top"><strong>{m.name}</strong>
              <span className={'price-chip ' + (!m.active ? 'off' : m.activeNow ? 'now' : 'wait')}>{!m.active ? 'Switched off' : m.activeNow ? 'Being served now' : 'Not served now'}</span></div>
            <p>{m.startTime}–{m.endTime}</p>
            <div className="price-week" role="img" aria-label={'Days: ' + DAYS.filter((d) => m.weekdays.includes(d.n)).map((d) => d.label).join(', ')}>
              {DAYS.map((d) => <span key={d.n} className={m.weekdays.includes(d.n) ? 'on' : ''}>{d.label}</span>)}</div>
            <p className="muted">Categories: {m.categoryNames.length > 0 ? m.categoryNames.join(', ') : 'none left'}</p>
            <div className="row"><button className="btn" disabled={busy} onClick={() => edit(m)}>Edit</button><button className="btn" disabled={busy} onClick={() => void switchTime(m)}>{m.active ? 'Switch off' : 'Switch on'}</button><button className="btn" disabled={busy} onClick={() => remove(m)}>Delete</button></div>
          </li>))}</ul>}
      </section>

      <form className="panel stack price-form" onSubmit={(e) => void save(e)} aria-label={editing ? 'Change menu time' : 'Add menu time'}>
        <h3>{editing ? 'Change menu time' : 'Add a menu time'}</h3>
        <label>Name<input required maxLength={60} value={draft.name} onChange={(e) => set({ name: e.target.value })} placeholder="e.g. Breakfast" /></label>
        <fieldset><legend>Categories served in this time</legend>
          {cats.length === 0 ? <p className="muted">Add categories to your menu first.</p>
            : <div className="price-checks">{cats.map((c) => <label key={c.id}><input type="checkbox" checked={draft.categories.includes(c.id)} onChange={() => set({ categories: toggle(draft.categories, c.id) })} />{c.name}</label>)}</div>}
        </fieldset>
        <fieldset><legend>Days</legend><div className="price-checks">{DAYS.map((d) => <label key={d.n}><input type="checkbox" checked={draft.days.includes(d.n)} onChange={() => set({ days: toggle(draft.days, d.n) })} />{d.label}</label>)}</div></fieldset>
        <div className="row"><label>From<input type="time" required value={draft.start} onChange={(e) => set({ start: e.target.value })} /></label><label>Until<input type="time" required value={draft.end} onChange={(e) => set({ end: e.target.value })} /></label></div>
        <p className="muted">An end time earlier than the start time carries past midnight, for example 22:00 to 02:00. A category in more than one menu time is served in any of them.</p>
        <label className="price-active"><input type="checkbox" checked={draft.active} onChange={(e) => set({ active: e.target.checked })} />Menu time is on</label>
        <div className="row"><button className="btn primary" disabled={busy || !outlet}>{editing ? 'Save changes' : 'Add menu time'}</button>{editing && <button type="button" className="btn" onClick={() => { setEditing(null); setDraft(blank()) }}>Cancel</button>}</div>
      </form>
    </div>
  )
}
