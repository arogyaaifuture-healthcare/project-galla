import { useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { clearLocalOrders, disableActionSounds, enableActionSounds, orderCreationPending, playActionSound, wasCreatedLocally } from '../lib/actionSounds'

/** Sounds are opt-in per tab. Order alerts use the latest 300 orders at the first outlet. */
export default function ActionSoundControl({ monitorOrders }: { monitorOrders: boolean }) {
  const [enabled, setEnabled] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const mounted = useRef(true)

  useEffect(() => {
    mounted.current = true
    const failed = (event: Event) => {
      setEnabled(false)
      setError((event as CustomEvent<string>).detail)
    }
    window.addEventListener('galla:action-sound-error', failed)
    return () => { mounted.current = false; window.removeEventListener('galla:action-sound-error', failed); disableActionSounds(); clearLocalOrders() }
  }, [])

  useEffect(() => {
    if (!enabled || !monitorOrders) return
    let active = true
    let inFlight = false
    let seen: Set<string> | null = null
    const tick = async () => {
      if (inFlight || orderCreationPending()) return
      inFlight = true
      try {
        const outlets = await api<{ id: string }[]>('/outlets')
        if (!outlets[0]) throw new Error('No outlet is available for order alerts.')
        const orders = await api<{ id: string }[]>(`/orders?outletId=${encodeURIComponent(outlets[0].id)}`)
        if (!active || orderCreationPending()) return
        setError(null)
        if (!seen) seen = new Set(orders.map((order) => order.id))
        else {
          if (orders.some((order) => !seen!.has(order.id) && !wasCreatedLocally(order.id))) playActionSound('order')
          for (const order of orders) seen.add(order.id)
        }
      } catch (e) {
        if (active) setError(e instanceof ApiError ? `Order alerts unavailable: ${e.message}` : e instanceof Error ? `Order alerts unavailable: ${e.message}` : 'Order alerts unavailable. Check your connection.')
      } finally { inFlight = false }
    }
    void tick()
    const timer = window.setInterval(() => void tick(), 15000)
    return () => { active = false; window.clearInterval(timer); clearLocalOrders() }
  }, [enabled, monitorOrders])

  async function toggle() {
    if (enabled) { disableActionSounds(); setEnabled(false); setError(null); return }
    setBusy(true); setError(null)
    try {
      await enableActionSounds()
      if (!mounted.current) { disableActionSounds(); return }
      setEnabled(true); playActionSound('order')
    } catch (e) { if (mounted.current) setError(e instanceof Error ? e.message : 'Could not enable sound.') }
    finally { if (mounted.current) setBusy(false) }
  }

  return <div className="sh-sound">
    <button className="sh-sound-button" type="button" aria-pressed={enabled} disabled={busy} title="Sounds last for this tab. New-order alerts check the first outlet every 15 seconds while this tab is open." onClick={() => void toggle()}>
      <span aria-hidden="true">{enabled ? '🔊' : '🔇'}</span> <span>Sound {enabled ? 'on' : 'off'}</span>
    </button>
    {error && <span className="sh-sound-error" role="alert">{error}</span>}
  </div>
}
