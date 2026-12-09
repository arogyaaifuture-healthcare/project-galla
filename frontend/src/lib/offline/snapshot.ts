import { offlineDb } from './db'

/**
 * Saved copies of the reference data a counter needs to keep working: outlet, menu and prices, tables, tax, settings.
 * Orders, bills and reports are never saved here. A copy belongs to one restaurant: if another restaurant signs in on
 * the same device, the old copies are removed first, so nobody ever sees someone else's menu.
 */
const SAVABLE = ['/outlets', '/catalog/pos', '/floor/areas', '/floor/tables', '/tax-profiles', '/stations', '/billing-settings', '/payment-accounts', '/sync/billing-pack']
export const isSavable = (path: string) => SAVABLE.some((p) => path === p || path.startsWith(p + '?') || path.startsWith(p + '/'))

let owner: string | null = null
const key = (path: string) => `${owner}|${path}`

/** Says which restaurant is signed in. When a different restaurant signs in on this device, what was saved for the previous one is removed first. */
export async function setSnapshotOwner(tenantId: string): Promise<void> {
  const changed = owner !== null && owner !== tenantId
  owner = tenantId
  try {
    if (changed) await offlineDb.snapshot.clear()
    else await offlineDb.snapshot.where('tenantId').notEqual(tenantId).delete()
  } catch { /* storage unavailable: the app simply cannot work offline */ }
}

/** Signing out removes the saved copies from this device. */
export async function clearSnapshot(): Promise<void> {
  owner = null
  try { await offlineDb.snapshot.clear() } catch { /* nothing to clear */ }
}

export async function saveCopy(path: string, data: unknown, at: number = Date.now()): Promise<void> {
  if (!owner || !isSavable(path) || data === undefined) return
  try { await offlineDb.snapshot.put({ key: key(path), tenantId: owner, path, savedAt: at, data: structuredClone(data) }) } catch { /* full or blocked: ignore */ }
}

export async function savedCopy<T>(path: string): Promise<{ data: T; savedAt: number } | null> {
  if (!owner || !isSavable(path)) return null
  try {
    const row = await offlineDb.snapshot.get(key(path))
    return row ? { data: row.data as T, savedAt: row.savedAt } : null
  } catch { return null }
}

export async function hasSavedMenu(): Promise<boolean> {
  if (!owner) return false
  try { return (await offlineDb.snapshot.where('tenantId').equals(owner).filter((r) => r.path.startsWith('/catalog/pos')).count()) > 0 } catch { return false }
}

/** Tells the rest of the app whether what is on screen came from the saved copy. */
export const SAVED_EVENT = 'galla:saved-copy'
export const LIVE_EVENT = 'galla:live'
