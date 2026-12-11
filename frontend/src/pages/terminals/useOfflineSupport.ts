import { useCallback, useEffect, useRef, useState } from 'react'
import { setLocalHandler } from '../../lib/api'
import { gateway, setOfflineUser } from '../../lib/offline/gateway'
import type { StaffEntry } from '../../lib/offline/db'
import { hasPin, rememberStaff } from '../../lib/offline/quickPin'
import { protectStorage, writeLog } from '../../lib/offline/log'
import { lockState, noteOnline, offlineSince, type LockState } from '../../lib/offline/guard'
import { LIVE_EVENT, savedCopy } from '../../lib/offline/snapshot'
import { pruneSynced, syncNow, syncSummary, type SyncSummary } from '../../lib/offline/sync'
import { thisTerminal, TERMINAL_CHANGED, TERMINAL_SWITCHED_OFF, type Terminal } from '../../lib/offline/terminal'

const EVERY_MS = 10_000
const NONE: SyncSummary = { pending: 0, parked: 0, synced: 0, lastError: null, nextTryAt: null, oldestAt: null }
/** With no activity for this long while offline, a counter whose user has a quick PIN asks for the PIN again. */
export const IDLE_MS = 10 * 60_000
export type OfflineSupport = {
  terminal: Terminal | null; summary: SyncSummary; lock: LockState; maxHours: number; offline: boolean; sendNow: (force?: boolean) => Promise<void>
  /** The person using the counter after a quick-PIN switch; null means the person who signed in. Only used while offline. */
  acting: StaffEntry | null; actAs: (e: StaffEntry | null) => void
  /** True when the counter was left alone for 10 minutes offline and wants the PIN again. */
  idleLocked: boolean; unlock: (e: StaffEntry | null) => void
  /** Call after a PIN was set, removed or switched off, so the screens re-read it. */
  pinChanged: () => void; pinVersion: number; protection: 'protected' | 'not-protected' | 'unknown'
  /** The role billing screens should follow: the switched-in cashier's, else the signed-in user's. */
  role: string
  /** The person who signed in with the password (not a quick-PIN switch). */
  signedInUserId: string
}

/**
 * Keeps a paired terminal working without internet: lets the order screens use the offline engines, sends what was done offline whenever the server can be reached,
 * and pauses billing when the offline limit has passed. Does nothing on a device that is not a paired terminal.
 */
export function useOfflineSupport(user: { tenantId: string; userId: string; role: string; name?: string }): OfflineSupport {
  const { tenantId, userId, role, name } = user
  const [terminal, setTerminal] = useState<Terminal | null>(null)
  const [summary, setSummary] = useState<SyncSummary>(NONE)
  const [lock, setLock] = useState<LockState>('OK')
  const [maxHours, setMaxHours] = useState(72)
  const [offline, setOffline] = useState(typeof navigator !== 'undefined' && navigator.onLine === false)

  const [acting, setActing] = useState<StaffEntry | null>(null)
  const [idleLocked, setIdleLocked] = useState(false)
  const [pinVersion, setPinVersion] = useState(0)
  const [currentHasPin, setCurrentHasPin] = useState(false)
  const [protection, setProtection] = useState<'protected' | 'not-protected' | 'unknown'>('unknown')
  const lastActive = useRef(Date.now())

  useEffect(() => { setLocalHandler(gateway); return () => { setLocalHandler(null); setOfflineUser(null) } }, [])
  useEffect(() => { setOfflineUser(acting ? { tenantId, userId: acting.userId, role: acting.role } : { tenantId, userId, role }) }, [tenantId, userId, role, acting])
  useEffect(() => { if (name) void rememberStaff(tenantId, { id: userId, name, role }) }, [tenantId, userId, name, role])
  useEffect(() => { void protectStorage().then(setProtection) }, [])
  // a quick-PIN switch is for offline use only: once the internet is back, actions go to the server as the person who signed in
  useEffect(() => { if (!offline) { setActing(null); setIdleLocked(false) } }, [offline])
  useEffect(() => { void hasPin(tenantId, acting?.userId ?? userId).then(setCurrentHasPin) }, [tenantId, userId, acting, pinVersion])
  useEffect(() => {
    if (!offline || !terminal || !currentHasPin) return
    lastActive.current = Date.now()
    const seen = () => { lastActive.current = Date.now() }
    const events = ['pointerdown', 'keydown', 'touchstart'] as const
    events.forEach((e) => window.addEventListener(e, seen, { passive: true }))
    const timer = window.setInterval(() => { if (Date.now() - lastActive.current >= IDLE_MS) { setIdleLocked((was) => { if (!was) void writeLog(tenantId, 'LOCK', 'Counter locked after 10 minutes without use'); return true }) } }, 15_000)
    return () => { events.forEach((e) => window.removeEventListener(e, seen)); window.clearInterval(timer) }
  }, [offline, terminal, currentHasPin, tenantId])

  const actAs = useCallback((e: StaffEntry | null) => { setActing(e && e.userId === userId ? null : e); void writeLog(tenantId, 'INFO', e ? `Counter now used by ${e.name}` : 'Counter back to the signed-in user') }, [tenantId, userId])
  const unlock = useCallback((e: StaffEntry | null) => { actAs(e); lastActive.current = Date.now(); setIdleLocked(false) }, [actAs])
  const pinChanged = useCallback(() => setPinVersion((v) => v + 1), [])

  const refresh = useCallback(async () => {
    const t = await thisTerminal(tenantId); setTerminal(t)
    if (!t) { setSummary(NONE); setLock('OK'); return null }
    setSummary(await syncSummary(tenantId))
    const pack = await savedCopy<{ offlineMaxHours?: number; offlineUntil?: string | null }>(`/sync/billing-pack?outletId=${t.outletId}`); const max = pack?.data.offlineMaxHours ?? 72
    setMaxHours(max); setLock(lockState(max, Date.now(), pack?.data.offlineUntil)); setOffline(offlineSince() !== null || navigator.onLine === false)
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

  return { terminal, summary, lock, maxHours, offline, sendNow, acting, actAs, idleLocked, unlock, pinChanged, pinVersion, protection, role: acting?.role ?? role, signedInUserId: userId }
}
