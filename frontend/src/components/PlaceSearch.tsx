import { useState } from 'react'

type Hit = { place_id: number; display_name: string; lat: string; lon: string }
const URL_SEARCH = 'https://nominatim.openstreetmap.org/search'

/**
 * Type a place name, press Search, pick the right one. Gives back "latitude, longitude" for the caller's pin box. Uses OpenStreetMap's free search
 * (one request per press, never while typing, as its rules ask). OpenStreetMap knows fewer shops than Google, so a manual pin or Google link still works.
 */
export default function PlaceSearch({ label, onPick, disabled }: { label: string; onPick: (pin: string, name: string) => void; disabled?: boolean }) {
  const [q, setQ] = useState(''); const [hits, setHits] = useState<Hit[] | null>(null); const [busy, setBusy] = useState(false); const [err, setErr] = useState<string | null>(null)
  async function search() {
    const text = q.trim(); if (text.length < 3) { setErr('Type at least 3 letters of the place, area or road.'); return }
    setBusy(true); setErr(null); setHits(null)
    try {
      const r = await fetch(`${URL_SEARCH}?format=jsonv2&limit=5&countrycodes=in&q=${encodeURIComponent(text)}`, { headers: { Accept: 'application/json' } })
      if (!r.ok) throw new Error('search failed')
      const list = (await r.json()) as Hit[]; setHits(list)
      if (list.length === 0) setErr('No place found. Try the area or road name, or paste a Google Maps link below.')
    } catch { setErr('Place search is not reachable right now. Paste a Google Maps link or the latitude and longitude below.') } finally { setBusy(false) }
  }
  return (
    <div className="stack place-search">
      <div className="row wrap">
        <label>{label}<input value={q} disabled={disabled} onChange={(e) => setQ(e.target.value)} onKeyDown={(e) => { if (e.key === 'Enter') { e.preventDefault(); void search() } }} placeholder="e.g. Spice Hub, Indiranagar, Bengaluru" /></label>
        <button type="button" className="btn" disabled={disabled || busy} onClick={() => void search()}>{busy ? 'Searching…' : 'Search place'}</button>
      </div>
      {err && <p role="alert" className="alert">{err}</p>}
      {hits && hits.length > 0 && <ul className="place-hits" aria-label="Places found">{hits.map((h) => (
        <li key={h.place_id}><button type="button" className="btn small" onClick={() => { onPick(`${Number(h.lat).toFixed(6)}, ${Number(h.lon).toFixed(6)}`, h.display_name); setHits(null); setErr(null) }}>{h.display_name}</button></li>))}</ul>}
    </div>)
}
