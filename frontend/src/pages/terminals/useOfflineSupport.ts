import { useCallback, useEffect, useState } from 'react'
import { setLocalHandler } from '../../lib/api'
import { gateway, setOfflineUser } from '../../lib/offline/gateway'
import { lockState, noteOnline, offlineSince, type LockState } from '../../lib/offline/guard'
import { LIVE_EVENT, savedCopy } from '../../lib/offline/snapshot'
import { pruneSynced, syncNow, syncSummary, type SyncSummary } from '../../lib/offline/sync'
import { thisTerminal, TERMINAL_CHANGED, TERMINAL_SWITCHED_OFF, type Terminal } from '../../lib/offline/terminal'

const EVERY_MS = 10_000
const NONE: SyncSummary = { pending: 0, parked: 0, synced: 0, lastError: null, nextTryAt: null }
export type OfflineSupport = { terminal: Terminal | null; summary: SyncSummary; lock: LockState; maxHours: number; offline: boolean; sendNow: (force?: boolean) => Promise<void> }

/**
 * Keeps a paired terminal working without internet: lets the order screens use the offline engines, sends what was done offline whenever the server can be reached,
 * and pauses billing when the offline limit has passed. Does nothing on a device that is not a paired terminal.
 */
export function useOfflineSupport(user: { tenantId: string; userId: string; role: string }): OfflineSupport {
  const { tenantId, userId, role } = user
  const [terminal, setTerminal] = useState<Terminal | null>(null)
  const [summary, setSummary] = useState<SyncSummary>(NONE)
  const [lock, setLock] = useState<LockState>('OK')
  const [maxHours, setMaxHours] = useState(72)
  const [offline, setOffline] = useState(typeof navigator !== 'undefined' && navigator.onLine === false)

  useEffect(() => { setOfflineUser({ tenantId, userId, role }); setLocalHandler(gateway); return () => { setLocalHandler(null); setOfflineUser(null) } }, [tenantId, userId, role])

  const refresh = useCallback(async () => {
    const t = await thisTerminal(tenantId); setTerminal(t)
    if (!t) { setSummary(NONE); setLock('OK'); return null }
    setSummary(await syncSummary(tenantId))
    const pack = await savedCopy<{ offlineMaxHours?: number }>(`/sync/billing-pack?outletId=${t.outletId}`); const max = pack?.data.offlineMaxHours ?? 72
    setMaxHours(max); setLock(lockState(max)); setOffline(offlineSince() !== null || navigator.onLine === false)
    return t
  }, [tenantId])

  const sendNow = useCallback(async (force = false) => {
    const t = await thisTerminal(tenantId); if (!t) return
    const out = await syncNow(t, { force }).catch(() => 'offline' as const)
    if (out === 'switched-off') window.dispatchEvent(new CustomEvent(TERMINAL_SWITCHED_OFF))
    await refresh()
  }, [tenantId, refresh])

  useEffect(() => {
    let stopped = false
    const tick = async () => { if (stopped) return; const t = await refresh(); if (t && !stopped && navigator.onLine !== false) await sendNow() }
    void tick(); void pruneSynced(tenantId).catch(() => 0)
    const timer = window.setInterval(() => void tick(), EVERY_MS)
    const live = () => { noteOnline(); void refresh() }
    const again = () => { setOffline(navigator.onLine === false); void tick() }
    const locked = () => void refresh()
    window.addEventListener(LIVE_EVENT, live); window.addEventListener('online', again); window.addEventListener('offline', again); window.addEventListener(TERMINAL_CHANGED, again); window.addEventListener('galla:offline-locked', locked)
    return () => { stopped = true; window.clearInterval(timer); window.removeEventListener(LIVE_EVENT, live); window.removeEventListener('online', again); window.removeEventListener('offline', again); window.removeEventListener(TERMINAL_CHANGED, again); window.removeEventListener('galla:offline-locked', locked) }
  }, [tenantId, refresh, sendNow])

  return { terminal, summary, lock, maxHours, offline, sendNow }
}
