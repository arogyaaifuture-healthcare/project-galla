import 'fake-indexeddb/auto'
import { beforeEach, describe, expect, it } from 'vitest'
import { BillSeriesFull, lastBillCounter, nextBillNumber, nextKotNo, nextOrderNo } from './counters'
import { offlineDb } from './db'
import type { Terminal } from './terminal'

const term = (over: Partial<Terminal> = {}): Terminal => ({ key: 'this', tenantId: 't1', deviceId: 'd1', outletId: 'o1', name: 'C1', seriesCode: 'C', deviceKey: 'k', pairedAt: 1, ...over })
beforeEach(async () => { await offlineDb.counters.clear() })

describe('terminal counters', () => {
  it('numbers bills one after another in the terminal’s own series', async () => {
    const t = term()
    expect((await nextBillNumber(t, '2026-27')).number).toBe('C-2026-27-000001')
    expect((await nextBillNumber(t, '2026-27')).number).toBe('C-2026-27-000002')
  })
  it('never gives the same number twice, even when asked at the same moment', async () => {
    const t = term(); const got = await Promise.all(Array.from({ length: 25 }, () => nextBillNumber(t, '2026-27')))
    expect(new Set(got.map((g) => g.number)).size).toBe(25); expect(Math.max(...got.map((g) => g.seq))).toBe(25)
  })
  it('starts again at 1 in a new financial year, and keeps each terminal apart', async () => {
    await nextBillNumber(term(), '2026-27'); await nextBillNumber(term(), '2026-27')
    expect((await nextBillNumber(term(), '2027-28')).number).toBe('C-2027-28-000001')
    expect((await nextBillNumber(term({ deviceId: 'd2', seriesCode: 'D' }), '2026-27')).number).toBe('D-2026-27-000001')
  })
  it('refuses once the year’s 999,999 numbers are used, rather than make a number that is too long', async () => {
    const t = term(); await offlineDb.counters.put({ key: 'd1|BILL|2026-27', deviceId: 'd1', kind: 'BILL', scope: '2026-27', last: 999_998, updatedAt: 1 })
    expect((await nextBillNumber(t, '2026-27')).number).toHaveLength(16)
    await expect(nextBillNumber(t, '2026-27')).rejects.toBeInstanceOf(BillSeriesFull)
    expect((await offlineDb.counters.get('d1|BILL|2026-27'))!.last).toBe(999_999)
  })
  it('numbers orders and kitchen tickets per business date, apart from bills', async () => {
    const t = term()
    expect(await nextOrderNo(t, '2026-12-09')).toBe('C-1'); expect(await nextOrderNo(t, '2026-12-09')).toBe('C-2'); expect(await nextOrderNo(t, '2026-12-10')).toBe('C-1')
    expect(await nextKotNo(t, '2026-12-09')).toBe('C-1'); expect((await nextBillNumber(t, '2026-27')).seq).toBe(1)
  })
  it('reports the latest bill counter for the heartbeat', async () => {
    const t = term(); expect(await lastBillCounter(t)).toBeNull()
    await nextBillNumber(t, '2026-27', 1000); await nextBillNumber(t, '2026-27', 2000)
    expect(await lastBillCounter(t)).toEqual({ seq: 2, fiscalYear: '2026-27' })
    await nextBillNumber(t, '2027-28', 3000); expect(await lastBillCounter(t)).toEqual({ seq: 1, fiscalYear: '2027-28' })
  })
})
