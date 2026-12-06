import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { __setCaching, api, setToken } from './api'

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

  describe('password change session refresh', () => {
    afterEach(() => { setToken(null); vi.restoreAllMocks() })
    it('refreshes an expired session once before retrying the password change', async () => {
      setToken('old-token')
      const calls: { url: string; authorization: string | undefined }[] = []
      vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
        const path = String(url)
        const authorization = (init?.headers as Record<string, string> | undefined)?.Authorization
        calls.push({ url: path, authorization })
        if (path.endsWith('/auth/refresh')) return new Response(JSON.stringify({ accessToken: 'refreshed-token' }), { status: 200 })
        if (authorization === 'Bearer old-token') return new Response('{}', { status: 401 })
        return new Response(JSON.stringify({ accessToken: 'changed-token' }), { status: 200 })
      })
      await expect(api('/auth/change-password', { method: 'POST', body: '{}' })).resolves.toEqual({ accessToken: 'changed-token' })
      expect(calls.map((c) => c.url.split('/').pop())).toEqual(['change-password', 'refresh', 'change-password'])
      expect(calls[2].authorization).toBe('Bearer refreshed-token')
    })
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
  it('reads subscription changes made by the platform on the next visit', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockImplementationOnce(() => ok({ upiConfigured: false }))
      .mockImplementationOnce(() => ok({ upiConfigured: true }))
    expect(await api('/subscription')).toEqual({ upiConfigured: false })
    expect(await api('/subscription')).toEqual({ upiConfigured: true })
  })
})
