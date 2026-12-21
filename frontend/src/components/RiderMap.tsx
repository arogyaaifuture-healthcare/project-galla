/** A small street map with the rider's last position, from OpenStreetMap's own embed (no key, no tracking script of ours). */
export default function RiderMap({ lat, lng, title = 'Rider position' }: { lat: number | string; lng: number | string; title?: string }) {
  const la = Number(lat), lo = Number(lng)
  if (!Number.isFinite(la) || !Number.isFinite(lo)) return null
  const d = 0.008
  const src = `https://www.openstreetmap.org/export/embed.html?bbox=${lo - d},${la - d},${lo + d},${la + d}&layer=mapnik&marker=${la},${lo}`
  return <iframe className="rider-map" title={title} src={src} loading="lazy" referrerPolicy="no-referrer" />
}
