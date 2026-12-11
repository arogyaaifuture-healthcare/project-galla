import { offlineDb, type LogEntry } from './db'

/** The newest entries kept on a terminal. Older ones are removed so the log never grows without end. */
export const LOG_LIMIT = 500

/** Writes one line of "what happened on this terminal". Never throws: a log must not break billing. */
export async function writeLog(tenantId: string, kind: LogEntry['kind'], text: string, now: number = Date.now()): Promise<void> {
  try {
    await offlineDb.log.add({ tenantId, at: now, kind, text: text.slice(0, 200) })
    const n = await offlineDb.log.where('tenantId').equals(tenantId).count()
    if (n > LOG_LIMIT + 50) { const extra = await offlineDb.log.where('tenantId').equals(tenantId).limit(n - LOG_LIMIT).primaryKeys(); await offlineDb.log.bulkDelete(extra) }
  } catch { /* storage unavailable */ }
}

/** The latest entries, newest first. */
export async function recentLog(tenantId: string, count = 20): Promise<LogEntry[]> {
  try { return (await offlineDb.log.where('tenantId').equals(tenantId).reverse().limit(count).toArray()).sort((a, b) => b.at - a.at || (b.id ?? 0) - (a.id ?? 0)) } catch { return [] }
}

/**
 * Asks the browser not to clear this terminal's saved data when the device is short of space. Returns whether the data is protected;
 * `unknown` means this browser cannot say, which the screen shows as a warning to keep the day-end routine strict.
 */
export async function protectStorage(): Promise<'protected' | 'not-protected' | 'unknown'> {
  try {
    const s = navigator.storage; if (!s?.persist || !s.persisted) return 'unknown'
    if (await s.persisted()) return 'protected'
    return (await s.persist()) ? 'protected' : 'not-protected'
  } catch { return 'unknown' }
}
