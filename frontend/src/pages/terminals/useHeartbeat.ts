import { useEffect } from 'react'
import { syncSummary } from '../../lib/offline/sync'
import { sendHeartbeat, thisTerminal, TERMINAL_CHANGED, TERMINAL_SWITCHED_OFF } from '../../lib/offline/terminal'

const EVERY_MS = 60_000

/** While signed in on a paired terminal, tells the server every minute that the terminal is alive. */
export function useHeartbeat(tenantId: string) {
  useEffect(() => {
    let stopped = false
    const beat = async () => {
      if (stopped || (typeof navigator !== 'undefined' && navigator.onLine === false)) return
      const t = await thisTerminal(tenantId)
      if (!t || stopped) return
      const n = await syncSummary(tenantId).catch(() => null)
      if ((await sendHeartbeat(t, n ? Math.min(1_000_000, n.pending + n.parked) : 0)) === 'switched-off') window.dispatchEvent(new CustomEvent(TERMINAL_SWITCHED_OFF))
    }
    void beat()
    const timer = window.setInterval(() => void beat(), EVERY_MS)
    const again = () => void beat()
    window.addEventListener(TERMINAL_CHANGED, again); window.addEventListener('online', again)
    return () => { stopped = true; window.clearInterval(timer); window.removeEventListener(TERMINAL_CHANGED, again); window.removeEventListener('online', again) }
  }, [tenantId])
}
