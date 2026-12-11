import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { forgetThisDevice, pairThisDevice, thisTerminal, TERMINAL_CHANGED, TERMINAL_SWITCHED_OFF, type Terminal } from '../../lib/offline/terminal'
import SyncIssues from './SyncIssues'
import { GapsCard, ImportUnsent, OfflineSettingsCard } from './OfflineAdmin'
import { clockOff, freeLetters, statusText, type NewTerminal, type TerminalRow } from './model'
import '../pricing/pricing.css'
import './terminals.css'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')
const when = (iso: string | null) => (iso ? new Date(iso).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' }) : 'never')
const until = (iso: string) => new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })

/** Billing counters (terminals): the owner adds one, opens Galla on it and types the one-time code once. Switching one off stops it at once. */
export default function TerminalsPage({ isOwner, tenantId }: { isOwner: boolean; tenantId: string }) {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [rows, setRows] = useState<TerminalRow[] | null>(null)
  const [mine, setMine] = useState<Terminal | null>(null)
  const [name, setName] = useState('')
  const [letter, setLetter] = useState('')
  const [code, setCode] = useState('')
  const [shown, setShown] = useState<{ name: string; pairingCode: string; pairingExpiresAt: string } | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [ok, setOk] = useState<string | null>(null)

  const load = useCallback(async (o: string) => { setRows(await api<TerminalRow[]>('/devices?outletId=' + o)) }, [])
  useEffect(() => {
    void thisTerminal(tenantId).then(setMine)
    api<{ id: string }[]>('/outlets').then(async (l) => { const o = l[0]?.id; if (!o) return; setOutlet(o); await load(o) }).catch((e) => setError(msg(e)))
  }, [load, tenantId])
  useEffect(() => {
    const off = () => { setMine(null); setOk(null); setError('The owner switched this counter off. It no longer bills.') }
    window.addEventListener(TERMINAL_SWITCHED_OFF, off); return () => window.removeEventListener(TERMINAL_SWITCHED_OFF, off)
  }, [])
  const free = rows ? freeLetters(rows) : []
  const pick = letter && free.includes(letter) ? letter : (free[0] ?? '')

  async function run(fn: () => Promise<unknown>, done: string | null) {
    setBusy(true); setError(null); setOk(null)
    try { await fn(); if (done) setOk(done); if (outlet) await load(outlet); return true } catch (e) { setError(msg(e)); return false } finally { setBusy(false) }
  }
  async function add(e: FormEvent) {
    e.preventDefault(); setShown(null)
    await run(async () => {
      const n = await api<NewTerminal>('/devices', { method: 'POST', body: JSON.stringify({ outletId: outlet, name: name.trim(), seriesCode: pick }) })
      setShown({ name: n.name, pairingCode: n.pairingCode, pairingExpiresAt: n.pairingExpiresAt }); setName(''); setLetter('')
    }, null)
  }
  const newCode = (r: TerminalRow) => { setShown(null); void run(async () => { const c = await api<{ pairingCode: string; pairingExpiresAt: string }>('/devices/' + r.id + '/pairing-code', { method: 'POST', body: '{}' }); setShown({ name: r.name, ...c }) }, null) }
  const switchOff = (r: TerminalRow) => {
    if (window.confirm(`Switch off ${r.name}? It stops working at once and cannot be switched on again. Its series letter ${r.seriesCode} is never reused.`)) void run(() => api('/devices/' + r.id + '/revoke', { method: 'POST', body: '{}' }), `${r.name} is switched off.`)
  }
  async function pairHere(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null); setOk(null)
    try { const t = await pairThisDevice(tenantId, code); setMine(t); setCode(''); setOk(`This device is now ${t.name}.`); window.dispatchEvent(new CustomEvent(TERMINAL_CHANGED)); if (outlet) await load(outlet) } catch (er) { setError(msg(er)) } finally { setBusy(false) }
  }
  async function unpairHere() {
    if (!window.confirm('Remove the pairing from this device? You will need a new code to pair it again.')) return
    await forgetThisDevice(); setMine(null); setOk('This device is no longer paired.')
  }

  return (
    <div className="workspace-page price-page term-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">🖥️</span>
        <div><p className="workspace-eyebrow">COUNTERS · BILLING WITHOUT INTERNET</p><h2>Terminals</h2>
          <p>Each billing counter that should keep working without internet is added here once. Every counter gets its own bill letter, so two counters never give the same bill number.</p></div></header>
      {error && <div role="alert" className="alert">{error}</div>}
      {ok && <p role="status">{ok}</p>}

      <section className="panel stack" aria-label="This device">
        <h3>This device</h3>
        {mine ? <>
          <p><strong>{mine.name}</strong> · bill letter <strong>{mine.seriesCode}</strong></p>
          <p className="muted">This device is paired. It tells Galla every minute that it is working.</p>
          <div className="row"><button className="btn" onClick={() => void unpairHere()}>Remove pairing from this device</button></div>
        </> : <form className="stack" onSubmit={(e) => void pairHere(e)} aria-label="Pair this device">
          <p className="muted">Not paired. To make this device a counter, ask the owner to add it below and read out the pairing code, then type it here.</p>
          <label>Pairing code<input value={code} onChange={(e) => setCode(e.target.value)} placeholder="ABCDE-FGHJK" autoComplete="off" autoCapitalize="characters" maxLength={20} required /></label>
          <div className="row"><button className="btn primary" disabled={busy || code.trim().length < 10}>Pair this device</button></div>
        </form>}
      </section>

      {shown && <section className="panel stack term-code" aria-label="Pairing code" role="status">
        <h3>Pairing code for {shown.name}</h3>
        <p className="term-code-value">{shown.pairingCode}</p>
        <p>Open Galla on that counter, sign in, go to Terminals and type this code. It works once and until {until(shown.pairingExpiresAt)}. Write it down now: it is not shown again.</p>
        <div className="row"><button className="btn" onClick={() => setShown(null)}>Done</button></div>
      </section>}

      <section className="panel stack" aria-label="Counters list">
        <h3>Your counters</h3>
        {!rows && !error && <p role="status">Loading…</p>}
        {rows && rows.length === 0 && <p className="muted">No counters yet. {isOwner ? 'Add your first one below.' : 'The owner can add one.'}</p>}
        {rows && rows.length > 0 && <ul className="price-list">{rows.map((r) => { const s = statusText(r); return (
          <li key={r.id} className={'price-rule' + (s.tone === 'now' ? ' now' : '')}>
            <div className="price-rule-top"><strong>{r.name}</strong> <span className="term-letter" title="Bill letter">{r.seriesCode}</span><span className={'price-chip ' + s.tone}>{s.text}</span></div>
            {r.status === 'PENDING' && r.pairingExpiresAt && <p className="muted">Pairing code valid until {until(r.pairingExpiresAt)}. Get a new one if it ran out.</p>}
            {r.status === 'ACTIVE' && <p className="muted">Last seen {when(r.lastSeenAt)}{r.pendingCount > 0 ? ` · ${r.pendingCount} not yet sent to Galla` : ''}{r.timesPaired > 1 ? ` · paired ${r.timesPaired} times` : ''}</p>}
            {r.status === 'ACTIVE' && clockOff(r) && <p className="price-overlap">The clock on this counter is wrong by {Math.round(Math.abs(r.clockSkewSeconds ?? 0) / 60)} minutes. Fix the date and time on that device so bill times are right.</p>}
            {isOwner && r.status === 'REVOKED' && <ImportUnsent deviceId={r.id} deviceName={r.name} />}
            {isOwner && r.status !== 'REVOKED' && <div className="row"><button className="btn" disabled={busy} onClick={() => newCode(r)}>{r.status === 'PENDING' ? 'New pairing code' : 'Pair again'}</button><button className="btn" disabled={busy} onClick={() => switchOff(r)}>Switch off</button></div>}
          </li>) })}</ul>}
      </section>

      {outlet && <OfflineSettingsCard outletId={outlet} isOwner={isOwner} />}
      {outlet && <GapsCard outletId={outlet} isOwner={isOwner} />}
      {outlet && <SyncIssues outletId={outlet} isOwner={isOwner} />}

      {isOwner && <form className="panel stack price-form" onSubmit={(e) => void add(e)} aria-label="Add counter">
        <h3>Add a counter</h3>
        <label>Name<input required maxLength={40} value={name} onChange={(e) => setName(e.target.value)} placeholder="e.g. Counter 1" /></label>
        <label>Bill letter
          <select value={pick} onChange={(e) => setLetter(e.target.value)} disabled={free.length === 0}>{free.map((l) => <option key={l} value={l}>{l}</option>)}</select></label>
        <p className="muted">Bills from this counter look like {pick || 'C'}-2026-27-000001. The letter is its own and is never reused, even after the counter is switched off. The letter B belongs to bills made on the main system.</p>
        <div className="row"><button className="btn primary" disabled={busy || !outlet || !pick || name.trim() === ''}>Add counter</button></div>
      </form>}
    </div>
  )
}
