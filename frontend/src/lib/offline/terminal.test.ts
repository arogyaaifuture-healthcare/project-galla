import 'fake-indexeddb/auto'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { __setCaching, setToken } from '../api'
import { nextBillNumber } from './counters'
import { offlineDb } from './db'
import { forgetThisDevice, pairThisDevice, sendHeartbeat, thisTerminal } from './terminal'

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
beforeEach(async () => { await offlineDb.terminal.clear(); vi.restoreAllMocks(); __setCaching(false); setToken('t') })

describe('this device as a terminal', () => {
  it('pairs with the code, keeps the key on the device, and only for that restaurant', async () => {
    const f = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ deviceId: 'd1', outletId: 'o1', name: 'Counter 1', seriesCode: 'C', deviceKey: 'galla_dev_x' }))
    const t = await pairThisDevice('t1', ' ABCDE-FGHJK ')
    expect(JSON.parse(f.mock.calls[0][1]?.body as string)).toEqual({ pairingCode: 'ABCDE-FGHJK' })
    expect(t.seriesCode).toBe('C'); expect((await thisTerminal('t1'))?.deviceKey).toBe('galla_dev_x')
    expect(await thisTerminal('t2')).toBeNull()
    await forgetThisDevice(); expect(await thisTerminal('t1')).toBeNull()
  })
  it('a wrong code pairs nothing', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ code: 'PAIRING_CODE_INVALID', detail: 'That code is not correct' }, 422))
    await expect(pairThisDevice('t1', 'WRONGCODE1')).rejects.toThrow('That code is not correct')
    expect(await thisTerminal('t1')).toBeNull()
  })
  it('the heartbeat sends the device key and reports ok', async () => {
    await offlineDb.terminal.put({ key: 'this', tenantId: 't1', deviceId: 'd1', outletId: 'o1', name: 'C1', seriesCode: 'C', deviceKey: 'galla_dev_x', pairedAt: 1 })
    const f = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ status: 'ACTIVE' }))
    expect(await sendHeartbeat((await thisTerminal('t1'))!)).toBe('ok')
    expect((f.mock.calls[0][1]?.headers as Record<string, string>)['X-Device-Key']).toBe('galla_dev_x')
    expect(String(f.mock.calls[0][0])).toContain('/sync/heartbeat')
  })
  it('the heartbeat also reports the latest bill counter', async () => {
    const t = { key: 'this' as const, tenantId: 't1', deviceId: 'd1', outletId: 'o1', name: 'C1', seriesCode: 'C', deviceKey: 'k', pairedAt: 1 }
    await offlineDb.counters.clear(); await nextBillNumber(t, '2026-27'); await nextBillNumber(t, '2026-27')
    const f = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ status: 'ACTIVE' }))
    await sendHeartbeat(t); expect(JSON.parse(f.mock.calls[0][1]?.body as string)).toMatchObject({ localSeq: 2, fiscalYear: '2026-27' })
  })
  it('a switched-off terminal forgets its pairing', async () => {
    await offlineDb.terminal.put({ key: 'this', tenantId: 't1', deviceId: 'd1', outletId: 'o1', name: 'C1', seriesCode: 'C', deviceKey: 'k', pairedAt: 1 })
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ code: 'DEVICE_REVOKED', detail: 'off' }, 403))
    expect(await sendHeartbeat((await thisTerminal('t1'))!)).toBe('switched-off'); expect(await thisTerminal('t1')).toBeNull()
  })
  it('no internet keeps the pairing and tries again later', async () => {
    await offlineDb.terminal.put({ key: 'this', tenantId: 't1', deviceId: 'd1', outletId: 'o1', name: 'C1', seriesCode: 'C', deviceKey: 'k', pairedAt: 1 })
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('offline'))
    expect(await sendHeartbeat((await thisTerminal('t1'))!)).toBe('unreachable'); expect(await thisTerminal('t1')).not.toBeNull()
  })
})
