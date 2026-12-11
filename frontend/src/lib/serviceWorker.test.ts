import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import { describe, expect, it, vi } from 'vitest'
import { registerServiceWorker, UPDATE_CHECK_MS } from './serviceWorker'

describe('registerServiceWorker', () => {
  it('does nothing in development', () => {
    const register = vi.fn(); registerServiceWorker({ PROD: false }, { serviceWorker: { register } as never })
    expect(register).not.toHaveBeenCalled()
  })
  it('does nothing in a browser without service workers', () => {
    expect(() => registerServiceWorker({ PROD: true }, {} as never)).not.toThrow()
  })
  it('registers /sw.js in production and ignores a failure', async () => {
    const register = vi.fn().mockRejectedValue(new Error('blocked'))
    Object.defineProperty(document, 'readyState', { value: 'complete', configurable: true })
    registerServiceWorker({ PROD: true }, { serviceWorker: { register } as never })
    await Promise.resolve()
    expect(register).toHaveBeenCalledWith('/sw.js')
  })
  it('lets a waiting new version take over only when nothing is unsent', async () => {
    vi.useFakeTimers(); Object.defineProperty(document, 'readyState', { value: 'complete', configurable: true })
    const postMessage = vi.fn(); const reg = { waiting: { postMessage }, addEventListener: vi.fn() }; const register = vi.fn().mockResolvedValue(reg)
    let empty = false; const canUpdate = vi.fn(async () => empty)
    registerServiceWorker({ PROD: true }, { serviceWorker: { register } as never }, canUpdate)
    await vi.advanceTimersByTimeAsync(0); expect(postMessage).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(UPDATE_CHECK_MS); expect(postMessage).not.toHaveBeenCalled()
    empty = true; await vi.advanceTimersByTimeAsync(UPDATE_CHECK_MS); expect(postMessage).toHaveBeenCalledWith({ type: 'SKIP_WAITING' }); expect(postMessage).toHaveBeenCalledTimes(1)
    vi.useRealTimers()
  })
  it('does nothing when no new version is waiting', async () => {
    Object.defineProperty(document, 'readyState', { value: 'complete', configurable: true })
    const canUpdate = vi.fn(async () => true); const register = vi.fn().mockResolvedValue({ waiting: null, addEventListener: vi.fn() })
    registerServiceWorker({ PROD: true }, { serviceWorker: { register } as never }, canUpdate); await new Promise((r) => setTimeout(r, 0)); expect(canUpdate).not.toHaveBeenCalled()
  })
})

/** Loads the real public/sw.js into a fake worker scope and drives its events. */
function worker(online: boolean) {
  const stores = new Map<string, Map<string, Response>>(); const handlers: Record<string, (e: unknown) => void> = {}
  const key = (r: Request | string) => (typeof r === 'string' ? r : new URL(r.url).pathname + new URL(r.url).search)
  const caches = {
    keys: async () => [...stores.keys()], delete: async (n: string) => stores.delete(n),
    open: async (n: string) => { if (!stores.has(n)) stores.set(n, new Map()); const m = stores.get(n)!; return { match: async (r: Request | string) => m.get(key(r)), put: async (r: Request | string, res: Response) => { m.set(key(r), res) } } },
  }
  const net = vi.fn(async (r: Request) => { if (!online) throw new TypeError('offline'); return new Response('net:' + new URL(r.url).pathname) })
  const scope = { addEventListener: (t: string, h: (e: unknown) => void) => { handlers[t] = h }, skipWaiting: vi.fn(), clients: { claim: vi.fn(async () => {}) }, location: { origin: 'https://app.test' } }
  runInNewContext(readFileSync('public/sw.js', 'utf8'), { self: scope, caches, fetch: net, URL, Response })
  const ask = async (path: string, init: { method?: string; mode?: string } = {}) => {
    let answer: Promise<Response> | undefined
    handlers.fetch({ request: { method: init.method ?? 'GET', mode: init.mode ?? 'cors', url: 'https://app.test' + path }, respondWith: (p: Promise<Response>) => { answer = p } })
    return answer ? await answer : undefined
  }
  return { ask, net, stores, handlers, scope }
}

describe('public/sw.js', () => {
  it('opens the saved page when a visitor is offline, after one online visit', async () => {
    const on = worker(true); const first = await on.ask('/', { mode: 'navigate' }); expect(await first!.text()).toBe('net:/')
    const saved = on.stores.get('galla-shell-v1-pages')!.get('/index.html')!
    const off = worker(false); off.stores.set('galla-shell-v1-pages', new Map([['/index.html', saved]]))
    expect(await (await off.ask('/pos', { mode: 'navigate' }))!.text()).toBe('net:/')
  })
  it('explains itself when nothing was saved yet', async () => {
    const r = (await worker(false).ask('/', { mode: 'navigate' }))!; expect(r.status).toBe(503); expect(await r.text()).toContain('needs the internet the first time')
  })
  it('keeps hashed assets and serves them without the network', async () => {
    const w = worker(true); await w.ask('/assets/app-123.js'); w.net.mockClear()
    expect(await (await w.ask('/assets/app-123.js'))!.text()).toBe('net:/assets/app-123.js'); expect(w.net).not.toHaveBeenCalled()
  })
  it('never touches the API, other sites, other methods or itself', async () => {
    const w = worker(true)
    expect(await w.ask('/api/v1/orders')).toBeUndefined(); expect(await w.ask('/sw.js')).toBeUndefined(); expect(await w.ask('/x.png', { method: 'POST' })).toBeUndefined()
  })
  it('shows the saved copy of an image and refreshes it', async () => {
    const w = worker(true); await w.ask('/foods/a.jpg'); await new Promise((r) => setTimeout(r, 0))
    const off = worker(false); off.stores.set('galla-shell-v1-files', w.stores.get('galla-shell-v1-files')!)
    expect(await (await off.ask('/foods/a.jpg'))!.text()).toBe('net:/foods/a.jpg')
  })
  it('does not take over by itself, only when the page says it is safe', async () => {
    const w = worker(true); expect(w.scope.skipWaiting).not.toHaveBeenCalled(); w.handlers.message({ data: { type: 'SOMETHING_ELSE' } }); expect(w.scope.skipWaiting).not.toHaveBeenCalled()
    w.handlers.message({ data: { type: 'SKIP_WAITING' } }); expect(w.scope.skipWaiting).toHaveBeenCalledTimes(1)
  })
  it('removes caches of an older version when it takes over', async () => {
    const w = worker(true); w.stores.set('galla-shell-v0-pages', new Map()); w.stores.set('galla-shell-v1-pages', new Map())
    await new Promise<void>((done) => w.handlers.activate({ waitUntil: (p: Promise<void>) => { void p.then(done) } }))
    expect([...w.stores.keys()]).toEqual(['galla-shell-v1-pages']); expect(w.scope.clients.claim).toHaveBeenCalled()
  })
})
