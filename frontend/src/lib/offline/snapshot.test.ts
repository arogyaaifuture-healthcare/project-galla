import 'fake-indexeddb/auto'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, api, setToken, __setCaching } from '../api'
import { offlineDb } from './db'
import { clearSnapshot, hasSavedMenu, isSavable, saveCopy, savedCopy, setSnapshotOwner } from './snapshot'

beforeEach(async () => { await clearSnapshot(); await offlineDb.snapshot.clear(); vi.restoreAllMocks(); __setCaching(false); setToken('t') })

describe('saved copies', () => {
  it('knows which data may be saved: reference data yes, orders and reports never', () => {
    for (const p of ['/outlets', '/outlets/o1', '/catalog/pos?outletId=o1', '/floor/tables?outletId=o1', '/tax-profiles', '/billing-settings?outletId=o1', '/sync/billing-pack?outletId=o1']) expect(isSavable(p), p).toBe(true)
    for (const p of ['/orders?outletId=o1', '/reports/daily-sales', '/users', '/auth/me', '/outletsx']) expect(isSavable(p), p).toBe(false)
  })
  it('saves and returns a copy for the signed-in restaurant only', async () => {
    await setSnapshotOwner('t1'); await saveCopy('/catalog/pos?outletId=o1', { items: [1] }, 1000)
    expect(await savedCopy('/catalog/pos?outletId=o1')).toEqual({ data: { items: [1] }, savedAt: 1000 })
    expect(await hasSavedMenu()).toBe(true)
    await saveCopy('/orders?outletId=o1', { x: 1 }); expect(await savedCopy('/orders?outletId=o1')).toBeNull()
  })
  it('removes the previous restaurant’s copies when a different one signs in', async () => {
    await setSnapshotOwner('t1'); await saveCopy('/outlets', [{ id: 'a' }])
    await setSnapshotOwner('t2'); expect(await savedCopy('/outlets')).toBeNull(); expect(await offlineDb.snapshot.count()).toBe(0)
  })
  it('keeps the copies of the same restaurant across a reload, and clears them on sign-out', async () => {
    await setSnapshotOwner('t1'); await saveCopy('/outlets', [{ id: 'a' }])
    await setSnapshotOwner('t1'); expect((await savedCopy('/outlets'))?.data).toEqual([{ id: 'a' }])
    await clearSnapshot(); expect(await offlineDb.snapshot.count()).toBe(0); expect(await savedCopy('/outlets')).toBeNull()
  })
  it('saves nothing when nobody is signed in', async () => {
    await saveCopy('/outlets', [1]); expect(await offlineDb.snapshot.count()).toBe(0)
  })
})

describe('api with the internet down', () => {
  const ok = (body: unknown) => new Response(JSON.stringify(body), { status: 200 })
  it('answers a menu request from the saved copy and says so', async () => {
    await setSnapshotOwner('t1')
    const spy = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(ok({ items: ['dosa'] }))
    expect(await api('/catalog/pos?outletId=o1')).toEqual({ items: ['dosa'] })
    await vi.waitFor(async () => expect(await savedCopy('/catalog/pos?outletId=o1')).not.toBeNull())
    const events: unknown[] = []; window.addEventListener('galla:saved-copy', (e) => events.push((e as CustomEvent).detail), { once: true })
    spy.mockRejectedValueOnce(new TypeError('Failed to fetch'))
    expect(await api('/catalog/pos?outletId=o1')).toEqual({ items: ['dosa'] })
    expect(events).toHaveLength(1)
  })
  it('still fails for data that is never saved, and for a change made offline', async () => {
    await setSnapshotOwner('t1'); vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('Failed to fetch'))
    await expect(api('/orders?outletId=o1')).rejects.toMatchObject({ code: 'NETWORK' })
    await expect(api('/outlets', { method: 'POST', body: '{}' })).rejects.toBeInstanceOf(ApiError)
  })
  it('fails plainly when nothing was saved yet', async () => {
    await setSnapshotOwner('t1'); vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('Failed to fetch'))
    await expect(api('/catalog/pos?outletId=o1')).rejects.toMatchObject({ code: 'NETWORK' })
  })
  it('does not use a saved copy when the server answers with an error', async () => {
    await setSnapshotOwner('t1'); await saveCopy('/outlets', [{ id: 'a' }])
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({ code: 'FORBIDDEN', message: 'no' }), { status: 403 }))
    await expect(api('/outlets')).rejects.toMatchObject({ status: 403 })
  })
})
