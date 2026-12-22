import { useRef } from 'react'

const km = (a: number, b: number, c: number, d: number) => {
  const r = Math.PI / 180, dl = (c - a) * r, dg = (d - b) * r
  const h = Math.sin(dl / 2) ** 2 + Math.cos(a * r) * Math.cos(c * r) * Math.sin(dg / 2) ** 2
  return 12742 * Math.asin(Math.sqrt(h))
}

/** Progress of 0..1 from the farthest distance seen so far; the bike never moves backwards. Null when there is no position or destination. */
export function progressOf(farthest: number, now: number | null): number {
  if (now == null || farthest <= 0) return 0
  return Math.min(1, Math.max(0, 1 - now / farthest))
}

/** A small animated road: the restaurant, a bike that moves as the rider's position updates, and the customer's door. */
export default function RideProgress({ lat, lng, destLat, destLng, arriving, delivered }: { lat: number | null; lng: number | null; destLat: number | null; destLng: number | null; arriving?: boolean; delivered?: boolean }) {
  const far = useRef(0)
  const dist = lat != null && lng != null && destLat != null && destLng != null ? km(lat, lng, destLat, destLng) : null
  if (dist != null && dist > far.current) far.current = dist
  const p = delivered ? 1 : arriving ? Math.max(0.9, progressOf(far.current, dist)) : progressOf(far.current, dist)
  const x = 40 + p * 240
  return (
    <figure className="ride" aria-label={`Your order is ${Math.round(p * 100)} percent of the way`} style={{ margin: 0 }}>
      <svg viewBox="0 0 320 90" width="100%" role="img" aria-hidden="true">
        <line x1="40" y1="62" x2="280" y2="62" stroke="currentColor" strokeOpacity=".25" strokeWidth="4" strokeDasharray="2 8" strokeLinecap="round" />
        <line x1="40" y1="62" x2={x} y2="62" stroke="#e8590c" strokeWidth="4" strokeLinecap="round" style={{ transition: 'all 1.2s ease' }} />
        <text x="40" y="82" textAnchor="middle" fontSize="22">🍳</text>
        <text x="280" y="82" textAnchor="middle" fontSize="22">🏠</text>
        <g style={{ transform: `translateX(${x}px)`, transition: 'transform 1.2s ease' }}>
          <text x="0" y="52" textAnchor="middle" fontSize="28" className="ride-bike">🛵</text>
        </g>
      </svg>
    </figure>
  )
}
