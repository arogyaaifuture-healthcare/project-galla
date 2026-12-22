import { useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { chooseOutlet } from '../lib/outlet'

type Outlet = { id: string; name: string }

/** The restaurant name in the top bar. With more than one outlet it opens a list to switch; the owner can add another outlet here. */
export default function OutletSwitcher({ name, role }: { name: string; role: string }) {
  const [open, setOpen] = useState(false); const [list, setList] = useState<Outlet[]>([]); const [adding, setAdding] = useState(false)
  const [nm, setNm] = useState(''); const [city, setCity] = useState(''); const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const box = useRef<HTMLDivElement>(null)
  useEffect(() => { void api<Outlet[]>('/outlets').then(setList).catch(() => undefined) }, [name])
  useEffect(() => {
    if (!open) return
    const off = (e: MouseEvent) => { if (box.current && !box.current.contains(e.target as Node)) setOpen(false) }
    document.addEventListener('mousedown', off); return () => document.removeEventListener('mousedown', off)
  }, [open])
  const canAdd = role === 'OWNER'
  if (list.length < 2 && !canAdd) return <span className="sh-rest"><span>{name || 'Your restaurant'}</span></span>
  const pick = (id: string) => { chooseOutlet(id); window.location.reload() }
  async function add() {
    if (!nm.trim()) { setErr('Enter the outlet name.'); return }
    setBusy(true); setErr(null)
    try { const o = await api<Outlet>('/outlets', { method: 'POST', body: JSON.stringify({ name: nm.trim(), city: city.trim() || undefined }) }); pick(o.id) }
    catch (e) { setErr(e instanceof ApiError ? e.message : 'Could not add the outlet. Please try again.'); setBusy(false) }
  }
  return (
    <div className="sh-rest outlet-switch" ref={box}>
      <button className="outlet-btn" aria-haspopup="true" aria-expanded={open} onClick={() => setOpen((o) => !o)}><span>{name || 'Your restaurant'}</span><span aria-hidden="true"> ▾</span></button>
      {open && <div className="outlet-pop" role="menu">
        {list.length > 1 && <ul className="plain" aria-label="Outlets">{list.map((o, i) => <li key={o.id}><button role="menuitem" className="outlet-row" aria-current={i === 0} onClick={() => (i === 0 ? setOpen(false) : pick(o.id))}>{o.name}{i === 0 ? ' (this one)' : ''}</button></li>)}</ul>}
        {canAdd && (adding
          ? <form className="stack" onSubmit={(e) => { e.preventDefault(); void add() }}>
              <label>Outlet name<input value={nm} onChange={(e) => setNm(e.target.value)} maxLength={120} autoFocus /></label>
              <label>City (optional)<input value={city} onChange={(e) => setCity(e.target.value)} maxLength={60} /></label>
              {err && <p role="alert" className="alert">{err}</p>}
              <div className="row"><button className="btn primary" disabled={busy}>Add outlet</button><button type="button" className="btn" onClick={() => { setAdding(false); setErr(null) }}>Cancel</button></div>
              <p className="muted">The new outlet starts with an empty menu. Copy yours from Central menu.</p>
            </form>
          : <button className="btn" onClick={() => setAdding(true)}>+ Add outlet</button>)}
      </div>}
    </div>
  )
}
