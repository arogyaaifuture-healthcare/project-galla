export type CustomerRow = { id: string; name: string; phone: string; balance: string; points: number }
export type Customer = { id: string; name: string; phone: string; email: string | null; notes: string | null; legalName: string | null; gstin: string | null; creditLimit: string; balance: string; creditAvailable: string; points: number; visits: number; spend: string; lastVisit: string | null }
export type LedgerEntry = { id: string; type: string; amount: string; billNumber: string | null; method: string | null; reference: string | null; reason: string | null; businessDate: string; createdAt: string }
export type PointsEntry = { id: string; type: string; points: number; billNumber: string | null; reason: string | null; expiresAt: string | null; createdAt: string }
export type CustomerDetail = { customer: Customer; ledger: LedgerEntry[]; points: PointsEntry[] }
export type Loyalty = { enabled: boolean; spendPerPoint: string; earnOn: 'GRAND_TOTAL' | 'TAXABLE_VALUE'; rupeesPerPoint: string; minRedeemPoints: number; maxRedeemPercent: string; expiryDays: number | null }
export type Reservation = { id: string; outletId: string; guestName: string; guestPhone: string | null; partySize: number; tableId: string | null; tableName: string | null; customerId: string | null; reservedFor: string; reservedUntil: string; durationMinutes: number; status: string; source: string; notes: string | null; seatedAt: string | null; cancelReason: string | null }
export type TokenRow = { orderId: string; label: string; state: 'PREPARING' | 'READY'; since: string }
