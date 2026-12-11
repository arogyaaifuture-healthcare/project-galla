import { offlineDb } from './db'
import { billNumber, deviceNo, MAX_BILL_SEQ } from './deviceRules'
import type { Terminal } from './terminal'

/** Thrown when a terminal has used all 999,999 bill numbers of a financial year. */
export class BillSeriesFull extends Error { constructor() { super('This counter has used all its bill numbers for the year. Ask the owner to add another counter.') } }

type Kind = 'BILL' | 'ORDER' | 'KOT' | 'SYNC'
const keyOf = (t: Terminal, kind: Kind, scope: string) => `${t.deviceId}|${kind}|${scope}`

/**
 * Hands out the next number in a counter. The read and the write happen in one database transaction, so two tabs or two quick taps
 * can never receive the same number. A number is only ever used once: nothing here goes backwards or reuses a gap.
 */
async function next(t: Terminal, kind: Kind, scope: string, max: number, onFull: () => Error, now: number): Promise<number> {
  const key = keyOf(t, kind, scope)
  return offlineDb.transaction('rw', offlineDb.counters, async () => {
    const row = await offlineDb.counters.get(key)
    const n = (row?.last ?? 0) + 1
    if (n > max) throw onFull()
    await offlineDb.counters.put({ key, deviceId: t.deviceId, kind, scope, last: n, updatedAt: now })
    return n
  })
}

/** Next bill number of this terminal for a financial year, e.g. `C-2026-27-000001`. Always allocated here, also while online (plan 24.4). */
export async function nextBillNumber(t: Terminal, fiscalYear: string, now: number = Date.now()): Promise<{ number: string; seq: number; fiscalYear: string }> {
  const seq = await next(t, 'BILL', fiscalYear, MAX_BILL_SEQ, () => new BillSeriesFull(), now)
  return { number: billNumber(t.seriesCode, fiscalYear, seq), seq, fiscalYear }
}
/** Next order number for a business date, e.g. `C-12`; the server adds its own order number when the order syncs. */
export async function nextOrderNo(t: Terminal, businessDate: string, now: number = Date.now()): Promise<string> {
  return deviceNo(t.seriesCode, await next(t, 'ORDER', businessDate, Number.MAX_SAFE_INTEGER, () => new Error('unreachable'), now))
}
export async function nextKotNo(t: Terminal, businessDate: string, now: number = Date.now()): Promise<string> {
  return deviceNo(t.seriesCode, await next(t, 'KOT', businessDate, Number.MAX_SAFE_INTEGER, () => new Error('unreachable'), now))
}

/** Next number in this terminal's own send sequence. The server refuses a number it has seen, which is how a repeated command is told apart from a new one. */
export async function nextSyncSeq(t: Terminal, now: number = Date.now()): Promise<number> {
  return next(t, 'SYNC', 'all', Number.MAX_SAFE_INTEGER, () => new Error('unreachable'), now)
}

/** Moves a counter up to at least `floor` and never down. Used after a re-pairing, so a number the server already has is not handed out again. */
export async function raiseCounter(t: Terminal, kind: Kind, scope: string, floor: number, now: number = Date.now()): Promise<void> {
  const key = keyOf(t, kind, scope)
  await offlineDb.transaction('rw', offlineDb.counters, async () => {
    const row = await offlineDb.counters.get(key)
    if ((row?.last ?? 0) < floor) await offlineDb.counters.put({ key, deviceId: t.deviceId, kind, scope, last: floor, updatedAt: now })
  })
}

/** The most recent bill counter of this terminal, reported to the server with each heartbeat so a lost browser can resume safely. */
export async function lastBillCounter(t: Terminal): Promise<{ seq: number; fiscalYear: string } | null> {
  try {
    const rows = await offlineDb.counters.where('deviceId').equals(t.deviceId).filter((r) => r.kind === 'BILL').toArray()
    if (rows.length === 0) return null
    const r = rows.reduce((a, b) => (b.updatedAt >= a.updatedAt ? b : a))
    return { seq: r.last, fiscalYear: r.scope }
  } catch { return null }
}
