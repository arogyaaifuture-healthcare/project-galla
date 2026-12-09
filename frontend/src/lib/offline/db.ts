import Dexie, { type EntityTable } from 'dexie'

/** One saved answer of the server, kept on this terminal so the menu, tables and settings are still there when the internet drops. */
export type SavedCopy = { key: string; tenantId: string; path: string; savedAt: number; data: unknown }

/** The pairing of this device as a billing terminal. It stays when someone signs out: the device is the owner's, not the signed-in person's. */
export type SavedTerminal = { key: 'this'; tenantId: string; deviceId: string; outletId: string; name: string; seriesCode: string; deviceKey: string; pairedAt: number }

/** The last number this terminal handed out. Kept for good (also across sign-out): forgetting it could make a number repeat. */
export type SavedCounter = { key: string; deviceId: string; kind: 'BILL' | 'ORDER' | 'KOT'; scope: string; last: number; updatedAt: number }

class OfflineDb extends Dexie {
  snapshot!: EntityTable<SavedCopy, 'key'>
  terminal!: EntityTable<SavedTerminal, 'key'>
  counters!: EntityTable<SavedCounter, 'key'>
  constructor() {
    super('galla-offline')
    this.version(1).stores({ snapshot: 'key, tenantId' })
    this.version(2).stores({ snapshot: 'key, tenantId', terminal: 'key' })
    this.version(3).stores({ snapshot: 'key, tenantId', terminal: 'key', counters: 'key, deviceId' })
  }
}
export const offlineDb = new OfflineDb()
