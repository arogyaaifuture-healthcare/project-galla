import { useEffect, useRef } from 'react'
import 'leaflet/dist/leaflet.css'
import './livemap.css'
import type * as L from 'leaflet'

export type Pt = { lat: number; lng: number }

/** Street map (OpenStreetMap tiles) with the rider's scooter gliding to each new position, the customer's pin and a dashed line between them. */
export default function LiveMap({ rider, dest }: { rider: Pt | null; dest: Pt | null }) {
  const box = useRef<HTMLDivElement>(null)
  const st = useRef<{ L: typeof L; map: L.Map; rm?: L.Marker; dm?: L.Marker; line?: L.Polyline; cur?: Pt; raf?: number; fitted?: boolean } | null>(null)

  useEffect(() => {
    let dead = false
    void import('leaflet').then((mod) => {
      const Lf = (mod as unknown as { default?: typeof L }).default ?? mod
      if (dead || !box.current) return
      const map = Lf.map(box.current, { zoomControl: true, attributionControl: true }).setView([rider?.lat ?? dest?.lat ?? 20.59, rider?.lng ?? dest?.lng ?? 78.96], rider || dest ? 15 : 5)
      Lf.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '&copy; OpenStreetMap contributors' }).addTo(map)
      st.current = { L: Lf, map }
      draw()
    })
    return () => { dead = true; const s = st.current; if (s) { if (s.raf) cancelAnimationFrame(s.raf); s.map.remove() } st.current = null }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  function draw() {
    const s = st.current; if (!s) return
    const { L: Lf, map } = s
    const icon = (emoji: string, cls: string) => Lf.divIcon({ className: 'lm-icon ' + cls, html: `<span>${emoji}</span>`, iconSize: [40, 40], iconAnchor: [20, 20] })
    if (dest) { if (!s.dm) s.dm = Lf.marker([dest.lat, dest.lng], { icon: icon('📍', 'lm-dest'), title: 'Customer' }).addTo(map); else s.dm.setLatLng([dest.lat, dest.lng]) }
    if (rider) {
      if (!s.rm) { s.rm = Lf.marker([rider.lat, rider.lng], { icon: icon('🛵', 'lm-rider'), title: 'Rider' }).addTo(map); s.cur = rider }
      else if (s.cur && (s.cur.lat !== rider.lat || s.cur.lng !== rider.lng)) {
        const from = s.cur; const to = rider; const t0 = performance.now(); const dur = 2500
        if (s.raf) cancelAnimationFrame(s.raf)
        const step = (now: number) => {
          const k = Math.min(1, (now - t0) / dur); const p = { lat: from.lat + (to.lat - from.lat) * k, lng: from.lng + (to.lng - from.lng) * k }
          s.cur = p; s.rm?.setLatLng([p.lat, p.lng]); if (dest) s.line?.setLatLngs([[p.lat, p.lng], [dest.lat, dest.lng]])
          if (k < 1) s.raf = requestAnimationFrame(step)
        }
        s.raf = requestAnimationFrame(step)
      }
    }
    if (rider && dest) { if (!s.line) s.line = Lf.polyline([[rider.lat, rider.lng], [dest.lat, dest.lng]], { color: '#f97316', weight: 4, dashArray: '8 8' }).addTo(map) }
    if (!s.fitted && (rider || dest)) {
      s.fitted = true
      if (rider && dest) map.fitBounds([[rider.lat, rider.lng], [dest.lat, dest.lng]], { padding: [50, 50], maxZoom: 16 })
      else { const p = (rider ?? dest)!; map.setView([p.lat, p.lng], 15) }
    }
  }
  useEffect(draw, [rider?.lat, rider?.lng, dest?.lat, dest?.lng]) // eslint-disable-line react-hooks/exhaustive-deps

  return <div ref={box} className="lm-map" role="img" aria-label="Live map with rider and customer" />
}
