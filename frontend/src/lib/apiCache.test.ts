import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { __setCaching, api } from './api'

const ok = (b: unknown) => Promise.resolve(new Response(JSON.stringify(b), { status: 200 }))
describe('api cache', () => {
  beforeEach(() => __setCaching(true))
  afterEach(() => { __setCaching(false); vi.restoreAllMocks() })
  it('serves repeated reads from memory, re-checks once in the background, and returns independent copies', async () => {
    const f = vi.spyOn(globalThis, 'fetch').mockImplementation(() => ok([{ id: 'o1' }]))
    const a = await api<{ id: string }[]>('/outlets'); a[0].id = 'changed'
    const b = await api<{ id: string }[]>('/outlets')
    const c = await api<{ id: string }[]>('/outlets')
    expect(f).toHaveBeenCalledTimes(2); expect(b[0].id).toBe('o1'); expect(c[0].id).toBe('o1')   // 1 real load + 1 background re-check, not one per read
  })
  it('empties the cache after a change so the user sees their own edit', async () => {
    const f = vi.spyOn(globalThis, 'fetch').mockImplementation(() => ok({ ok: 1 }))
    await api('/tax-profiles'); await api('/tax-profiles', { method: 'POST', body: '{}' }); await api('/tax-profiles')
    expect(f).toHaveBeenCalledTimes(3)
  })
  it('never caches live data or failures', async () => {
    const f = vi.spyOn(globalThis, 'fetch').mockImplementation(() => ok([]))
    await api('/kitchen/board'); await api('/kitchen/board'); expect(f).toHaveBeenCalledTimes(2)
    f.mockImplementationOnce(() => Promise.resolve(new Response('{}', { status: 500 })))
    await expect(api('/tax-profiles')).rejects.toThrow(); await api('/tax-profiles'); expect(f).toHaveBeenCalledTimes(4)
  })
})
