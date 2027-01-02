export type DeliveryEvent = { status: string; at: string; note: string | null }
export type Delivery = { id: string; orderId: string; orderNo: number; status: string; customerName: string; customerPhone: string; addressText: string; destLat: number | null; destLng: number | null; distanceKm: string | null; chargeOverride: string | null; riderId: string | null; riderName: string | null; riderType: string | null; etaMinutes: number | null; trackingToken: string; partnerOrder: boolean; partnerName: string | null; externalRef: string | null; createdAt: string; timeline: DeliveryEvent[] }
export type Rider = { id: string; outletId: string; name: string; phone: string; vehicle: string | null; riderType: 'OWN' | 'PARTNER'; partnerName: string | null; userId: string | null; active: boolean; status: 'AVAILABLE' | 'BUSY' | 'OFFLINE' }
export type DeliverySettings = { mode: 'NONE' | 'FLAT' | 'DISTANCE_SLABS'; flatCharge: string | null; freeAbove: string | null; maxRadiusKm: string | null; distanceFactor: string; taxProfileId: string | null; latitude: number | null; longitude: number | null; arrivingRadiusM: number; avgSpeedKmph: number }
export type Slab = { fromKm: string; toKm: string; charge: string }
export type Quote = { distanceKm: string | null; charge: string; reason: string }
export type RiderJob = { id: string; orderNo: number; status: string; customerName: string; customerPhone: string; addressText: string; destLat: number | null; destLng: number | null; cashToCollect: string; distanceKm: string | null }
export type Track = { status: string; timeline: DeliveryEvent[]; outletName: string; outletPhone: string | null; riderFirstName: string | null; destLat: number | null; destLng: number | null; riderLocation: { latitude: number; longitude: number; at: string } | null; etaMinutes: number | null; arriving: boolean }

export const STATUS_LABEL: Record<string, string> = { PLACED: 'Placed', PREPARING: 'Preparing', READY: 'Ready for pickup', ASSIGNED: 'Rider assigned', PICKED_UP: 'Out for delivery', DELIVERED: 'Delivered', CANCELLED: 'Cancelled', FAILED: 'Could not deliver' }

/** Finds a latitude and longitude in what staff paste from a map app: "12.97,77.59", or a Google Maps link containing @12.97,77.59 or q=12.97,77.59. */
export function parseMapPoint(text: string): { lat: number; lng: number } | null {
  const m = /(?:@|q=|ll=|^\s*)(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)/.exec(text.trim())
  if (!m) return null
  const lat = Number(m[1]), lng = Number(m[2])
  return lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180 ? { lat, lng } : null
}
export const trackLink = (token: string) => `${window.location.origin}/track/${token}`
export const trackTokenFromPath = (pathname: string): string | null => { const m = /^\/track\/([A-Za-z0-9_-]{16,64})\/?$/.exec(pathname); return m ? m[1] : null }
export const mapsLink = (lat: number | null, lng: number | null, address: string) => lat != null && lng != null ? `https://www.google.com/maps/dir/?api=1&destination=${lat},${lng}` : `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(address)}`

export type RiderOffer = { deliveryId: string; orderNo: number; customerName: string; addressText: string; distanceKm: string | null; cashToCollect: string; expiresAt: string; secondsLeft: number }
export type RiderSummary = { name: string; status: string; deliveredToday: number; failedToday: number; activeNow: number; deliveredTotal: number; avgMinutesToday: string | null; rating: string | null; ratingCount: number }
export type OpenOffer = { deliveryId: string; riderId: string; riderName: string; expiresAt: string }
export type OfferSettings = { enabled: boolean; seconds: number }
