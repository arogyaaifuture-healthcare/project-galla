import { useCallback, useEffect, useState, type ChangeEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import { rejectedText } from './model'
import './terminals.css'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')
const when = (iso: string) => new Date(iso).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' })

type Settings = { offlineEnabled: boolean; offlineMaxHours: number }
/** How long a counter may keep billing without internet, or whether it may at all. Owner changes it; manager can see it. */
export function OfflineSettingsCard({ outletId, isOwner }: { outletId: string; isOwner: boolean }) {
  const [s, setS] = useState<Settings | null>(null); const [hours, setHours] = useState('72')
  const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  useEffect(() => { api<Settings>(`/outlets/${outletId}/offline-settings`).then((r) => { setS(r); setHours(String(r.offlineMaxHours)) }).catch((e) => setError(msg(e))) }, [outletId])
  async function save() {
    if (!s) return; const n = Number(hours)
    if (!Number.isInteger(n) || n < 1 || n > 720) { setError('Hours must be a whole number from 1 to 720.'); return }
    setBusy(true); setError(null); setOk(null)
    try { const r = await api<Settings>(`/outlets/${outletId}/offline-settings`, { method: 'PUT', body: JSON.stringify({ offlineEnabled: s.offlineEnabled, offlineMaxHours: n }) }); setS(r); setOk('Saved. Counters pick this up the next time they are online.') } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  if (!s && !error) return null
  return (
    <section className="panel stack" aria-label="Offline billing settings">
      <h3>Offline billing rules</h3>
      {error && <div role="alert" className="alert">{error}</div>}{ok && <p role="status">{ok}</p>}
      {s && <>
        <label className="setup-check"><input type="checkbox" checked={s.offlineEnabled} disabled={!isOwner} onChange={(e) => setS({ ...s, offlineEnabled: e.target.checked })} /> Counters may keep billing without internet</label>
        <label>Longest time a counter may stay offline (hours)<input inputMode="numeric" value={hours} disabled={!isOwner || !s.offlineEnabled} onChange={(e) => setHours(e.target.value.replace(/\D/g, ''))} maxLength={3} /></label>
        <p className="muted">When the time is over, the counter pauses billing until it is online again. Unsent orders stay safe on the counter. {isOwner ? '' : 'Only the owner can change this.'}</p>
        {isOwner && <div className="row"><button className="btn" disabled={busy} onClick={() => void save()}>Save</button></div>}
      </>}
    </section>)
}

type Gap = { id: string; deviceName: string; series: string; fiscalYear: string; fromSeq: number; toSeq: number; cause: string; status: string; explanation: string | null; detectedAt: string }
const pad = (n: number) => String(n).padStart(6, '0')
const causeText = (c: string) => (c === 'STORAGE_LOST' ? 'The counter lost its saved data and was paired again' : 'Numbers were skipped before the counter sent its orders')
/** Bill numbers that were used by a counter but never reached Galla. The law wants them explained, so the owner writes one line per gap. */
export function GapsCard({ outletId, isOwner }: { outletId: string; isOwner: boolean }) {
  const [gaps, setGaps] = useState<Gap[] | null>(null); const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const load = useCallback(async () => { try { setGaps(await api<Gap[]>(`/sync/gaps?outletId=${outletId}&status=OPEN`)) } catch (e) { setError(msg(e)) } }, [outletId])
  useEffect(() => { void load() }, [load])
  async function explain(g: Gap) {
    const text = window.prompt('Why are these bill numbers missing? (5 to 300 letters)'); if (!text) return
    if (text.trim().length < 5) { setError('Please write at least 5 letters.'); return }
    setBusy(true); setError(null); setOk(null)
    try { await api(`/sync/gaps/${g.id}/explain`, { method: 'POST', body: JSON.stringify({ explanation: text.trim() }) }); setOk('Explanation saved.') } catch (e) { setError(msg(e)) } finally { setBusy(false); await load() }
  }
  if (!gaps && !error) return null
  return (
    <section className="panel stack" aria-label="Missing bill numbers">
      <h3>Missing bill numbers</h3>
      {error && <div role="alert" className="alert">{error}</div>}{ok && <p role="status">{ok}</p>}
      {gaps && gaps.length === 0 && !error && <p className="muted">No bill numbers are missing. Every number a counter used has reached Galla.</p>}
      {gaps && gaps.length > 0 && <ul className="price-list">{gaps.map((g) => (
        <li key={g.id} className="price-rule"><div className="price-rule-top"><strong>{g.series}-{g.fiscalYear}-{pad(g.fromSeq)}{g.toSeq > g.fromSeq ? ` to ${pad(g.toSeq)}` : ''}</strong></div>
          <p>{causeText(g.cause)}.</p><p className="muted">{g.deviceName} · found {when(g.detectedAt)}</p>
          {isOwner ? <div className="row"><button className="btn" disabled={busy} onClick={() => void explain(g)}>Explain</button></div> : <p className="muted">The owner needs to explain this.</p>}</li>))}</ul>}
    </section>)
}

type FinalOut = { results: { commandId: string; result: string; error?: string | null }[] }
/** Takes in the "unsent orders" file of a counter that was switched off, within 7 days. Sent in groups of 50. */
export function ImportUnsent({ deviceId, deviceName }: { deviceId: string; deviceName: string }) {
  const [note, setNote] = useState<string | null>(null); const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  async function pick(e: ChangeEvent<HTMLInputElement>) {
    const f = e.target.files?.[0]; e.target.value = ''; if (!f) return
    setBusy(true); setError(null); setNote(null)
    try {
      let doc: { app?: string; kind?: string; orders?: unknown[] }
      try { doc = JSON.parse(await f.text()) } catch { throw new Error('That file is not a Galla unsent-orders file.') }
      if (doc.app !== 'galla' || doc.kind !== 'unsynced-orders' || !Array.isArray(doc.orders)) throw new Error('That file is not a Galla unsent-orders file.')
      if (doc.orders.length === 0) throw new Error('The file has no orders in it.')
      let taken = 0; let refused: string[] = []
      for (let i = 0; i < doc.orders.length; i += 50) {
        const out = await api<FinalOut>(`/sync/final/${deviceId}`, { method: 'POST', body: JSON.stringify({ orders: doc.orders.slice(i, i + 50) }) })
        for (const r of out.results) { if (r.result === 'REJECTED') refused = [...refused, rejectedText(r.error ?? null)]; else taken++ }
      }
      setNote(`${taken} order${taken === 1 ? '' : 's'} taken in from ${deviceName}.${refused.length ? ` ${refused.length} not accepted: ${[...new Set(refused)].join(' ')}` : ''}`)
    } catch (er) { setError(er instanceof Error && !(er instanceof ApiError) ? er.message : msg(er)) } finally { setBusy(false) }
  }
  return (
    <div className="stack">
      <label className="btn">Import unsent orders file<input type="file" accept="application/json,.json" hidden disabled={busy} onChange={(e) => void pick(e)} /></label>
      <p className="muted">For orders this counter never managed to send. Allowed for 7 days after it was switched off.</p>
      {error && <div role="alert" className="alert">{error}</div>}{note && <p role="status">{note}</p>}
    </div>)
}
