import Dexie, { type EntityTable } from 'dexie'

/** One saved answer of the server, kept on this terminal so the menu, tables and settings are still there when the internet drops. */
export type SavedCopy = { key: string; tenantId: string; path: string; savedAt: number; data: unknown }

class OfflineDb extends Dexie {
  snapshot!: EntityTable<SavedCopy, 'key'>
  constructor() {
    super('galla-offline')
    this.version(1).stores({ snapshot: 'key, tenantId' })
  }
}
export const offlineDb = new OfflineDb()
