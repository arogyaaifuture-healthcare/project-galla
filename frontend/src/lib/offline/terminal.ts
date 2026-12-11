import { api, ApiError } from '../api'
import { lastBillCounter, raiseCounter } from './counters'
import { offlineDb, type SavedTerminal } from './db'
import { dropStaff } from './quickPin'

export type Terminal = SavedTerminal
type Paired = { deviceId: string; outletId: string; name: string; seriesCode: string; deviceKey: string; resume?: { fiscalYear: string; seq: number }[]; syncSeq?: number; days?: { businessDate: string; orderNo: number; kotNo: number }[] }

/** The pairing saved on this device, if it belongs to the restaurant that is signed in. */
export async function thisTerminal(tenantId: string): Promise<Terminal | null> {
  try { const t = await offlineDb.terminal.get('this'); return t && t.tenantId === tenantId ? t : null } catch { return null }
}

/** Pairs this device with the one-time code the owner got on the Terminals page. */
export async function pairThisDevice(tenantId: string, code: string): Promise<Terminal> {
  const p = await api<Paired>('/devices/pair', { method: 'POST', body: JSON.stringify({ pairingCode: code.trim() }) })
  const t: Terminal = { key: 'this', tenantId, deviceId: p.deviceId, outletId: p.outletId, name: p.name, seriesCode: p.seriesCode, deviceKey: p.deviceKey, pairedAt: Date.now() }
  await offlineDb.terminal.put(t)
  // pairing again (e.g. browser data was lost): carry on past every number Galla already holds or that may already be printed
  for (const r of p.resume ?? []) await raiseCounter(t, 'BILL', r.fiscalYear, r.seq - 1)
  if (p.syncSeq) await raiseCounter(t, 'SYNC', 'all', p.syncSeq)
  for (const d of p.days ?? []) { await raiseCounter(t, 'ORDER', d.businessDate, d.orderNo); await raiseCounter(t, 'KOT', d.businessDate, d.kotNo) }
  return t
}

export async function forgetThisDevice(): Promise<void> { try { await offlineDb.terminal.clear() } catch { /* nothing saved */ } }

export const TERMINAL_CHANGED = 'galla:terminal-changed'
export const TERMINAL_SWITCHED_OFF = 'galla:terminal-off'

/**
 * Tells the server this terminal is alive. Returns false when the owner switched it off (or the key is no longer known), and then the pairing is removed from this device.
 * It also tells the server the terminal's latest bill number, so a replacement terminal can resume safely. `pendingCount` is how many orders on this counter the server does not have yet.
 */
export async function sendHeartbeat(t: Terminal, pendingCount = 0): Promise<'ok' | 'switched-off' | 'unreachable'> {
  try {
    const c = await lastBillCounter(t)
    const out = await api<{ disabledUserIds?: string[] }>('/sync/heartbeat', { method: 'POST', headers: { 'X-Device-Key': t.deviceKey }, body: JSON.stringify({ pendingCount, localSeq: c?.seq, fiscalYear: c?.fiscalYear, appVersion: 'web', clientTime: new Date().toISOString() }) })
    if (out?.disabledUserIds?.length) await dropStaff(t.tenantId, out.disabledUserIds)   // people the owner switched off lose their quick PIN here
    return 'ok'
  } catch (e) {
    if (e instanceof ApiError && (e.code === 'DEVICE_REVOKED' || e.code === 'DEVICE_NOT_PAIRED')) { await forgetThisDevice(); return 'switched-off' }
    return 'unreachable'
  }
}
