import Dexie, { type EntityTable } from 'dexie'

/** One saved answer of the server, kept on this terminal so the menu, tables and settings are still there when the internet drops. */
export type SavedCopy = { key: string; tenantId: string; path: string; savedAt: number; data: unknown }

/** The pairing of this device as a billing terminal. It stays when someone signs out: the device is the owner's, not the signed-in person's. */
export type SavedTerminal = { key: 'this'; tenantId: string; deviceId: string; outletId: string; name: string; seriesCode: string; deviceKey: string; pairedAt: number }

/** The last number this terminal handed out. Kept for good (also across sign-out): forgetting it could make a number repeat. */
export type SavedCounter = { key: string; deviceId: string; kind: 'BILL' | 'ORDER' | 'KOT' | 'SYNC'; scope: string; last: number; updatedAt: number }

/** An order made on this terminal while offline, kept until it has reached the server. */
export type LocalItem = { id: string; menuItemId: string; variantId: string | null; name: string; quantity: string; unitPrice: string; listUnitPrice: string; notes: string | null
  status: 'ACTIVE' | 'CANCELLED'; kotId: string | null; stationId: string | null; taxProfileId: string | null; modifiers: { id?: string; name: string; price: string }[]; createdAt: string; billId: string | null }
export type LocalKot = { id: string; kotNo: string; stationId: string | null; stationName: string | null; itemIds: string[]; sentAt: string }
export type LocalOrder = { id: string; tenantId: string; outletId: string; deviceId: string; orderNo: string; orderType: string; tableId: string | null; tableName: string | null
  status: 'OPEN' | 'BILLED' | 'PAID' | 'CANCELLED'; notes: string | null; items: LocalItem[]; kots: LocalKot[]; createdAt: string; businessDate: string }

/** A bill made on this terminal while offline, exactly as the bill screen reads it, plus what is needed to sync it. */
export type LocalBill = { id: string; tenantId: string; orderId: string; deviceId: string; userId: string; seq: number; fiscalYear: string; businessDate: string; itemIds: string[]; discount?: { type: 'PERCENT' | 'AMOUNT'; value: string } | null; bill: import('../../pages/pos/types').Bill }

/** The sync state of one order on this terminal: what the server has been sent, and how many tries failed. Kept apart from the order so the order itself never changes because of syncing. */
export type SyncState = { orderId: string; tenantId: string; commandId: string; deviceSeq: number; fingerprint: string; status: 'PENDING' | 'SYNCED' | 'PARKED'; serverOrderNo: number | null; failures: number; nextTryAt: number; lastError: string | null; updatedAt: number }

/** A person who has signed in on this terminal, so they can switch back with a quick PIN with no internet. Only a salted PBKDF2 hash is kept, never the password. */
export type StaffEntry = { key: string; tenantId: string; userId: string; name: string; role: string; salt: string | null; hash: string | null; failures: number; disabled: boolean; updatedAt: number }
/** What happened on this terminal (sends, answers, prints), newest last; only the latest 500 are kept. */
export type LogEntry = { id?: number; tenantId: string; at: number; kind: 'SYNC' | 'PRINT' | 'LOCK' | 'INFO'; text: string }

class OfflineDb extends Dexie {
  snapshot!: EntityTable<SavedCopy, 'key'>
  terminal!: EntityTable<SavedTerminal, 'key'>
  counters!: EntityTable<SavedCounter, 'key'>
  orders!: EntityTable<LocalOrder, 'id'>
  bills!: EntityTable<LocalBill, 'id'>
  sync!: EntityTable<SyncState, 'orderId'>
  staff!: EntityTable<StaffEntry, 'key'>
  log!: EntityTable<LogEntry, 'id'>
  constructor() {
    super('galla-offline')
    this.version(1).stores({ snapshot: 'key, tenantId' })
    this.version(2).stores({ snapshot: 'key, tenantId', terminal: 'key' })
    this.version(3).stores({ snapshot: 'key, tenantId', terminal: 'key', counters: 'key, deviceId' })
    this.version(4).stores({ snapshot: 'key, tenantId', terminal: 'key', counters: 'key, deviceId', orders: 'id, tenantId, status' })
    this.version(5).stores({ snapshot: 'key, tenantId', terminal: 'key', counters: 'key, deviceId', orders: 'id, tenantId, status', bills: 'id, tenantId, orderId' })
    this.version(6).stores({ snapshot: 'key, tenantId', terminal: 'key', counters: 'key, deviceId', orders: 'id, tenantId, status', bills: 'id, tenantId, orderId', sync: 'orderId, tenantId, status' })
    this.version(7).stores({ snapshot: 'key, tenantId', terminal: 'key', counters: 'key, deviceId', orders: 'id, tenantId, status', bills: 'id, tenantId, orderId', sync: 'orderId, tenantId, status', staff: 'key, tenantId', log: '++id, tenantId, at' })
  }
}
export const offlineDb = new OfflineDb()
