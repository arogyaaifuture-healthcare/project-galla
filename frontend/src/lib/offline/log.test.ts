import 'fake-indexeddb/auto'
import { beforeEach, describe, expect, it } from 'vitest'
import { offlineDb } from './db'
import { LOG_LIMIT, protectStorage, recentLog, writeLog } from './log'

describe('terminal log', () => {
  beforeEach(async () => { await offlineDb.log.clear() })
  it('returns the newest lines first and keeps restaurants apart', async () => {
    await writeLog('t1', 'SYNC', 'one', 1); await writeLog('t1', 'SYNC', 'two', 2); await writeLog('t2', 'INFO', 'other', 3)
    expect((await recentLog('t1')).map((l) => l.text)).toEqual(['two', 'one']); expect(await recentLog('t2')).toHaveLength(1)
  })
  it('keeps only the latest 500', async () => {
    for (let i = 0; i < LOG_LIMIT + 60; i++) await writeLog('t1', 'INFO', `n${i}`, i)
    const n = await offlineDb.log.where('tenantId').equals('t1').count(); expect(n).toBeLessThanOrEqual(LOG_LIMIT + 50); expect(n).toBeGreaterThanOrEqual(LOG_LIMIT)
    expect((await recentLog('t1', 1))[0].text).toBe(`n${LOG_LIMIT + 59}`)
  })
  it('says unknown when the browser cannot protect storage', async () => { expect(await protectStorage()).toBe('unknown') })
})
