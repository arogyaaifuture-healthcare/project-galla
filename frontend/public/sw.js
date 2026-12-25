/* Galla service worker: lets the app open with no internet.
 * - Pages: network first, so an online visitor always gets the newest version; the last good copy is the fallback.
 * - /assets/* (file names carry a hash): cache first, they never change.
 * - Other same-site files (images, icons): show the saved copy, refresh it in the background.
 * - /api/* and anything not a GET: never touched here. Data for offline billing is kept by the app itself, not by this file.
 * - A new version waits until the app says it is safe (no unsent offline orders), then takes over. It never swaps in the middle of unsent work.
 */
const VERSION = 'galla-shell-v1'
const PAGES = VERSION + '-pages'
const ASSETS = VERSION + '-assets'
const FILES = VERSION + '-files'

// No skipWaiting() here: a new version stays waiting until the page sends SKIP_WAITING (see src/lib/serviceWorker.ts). On the very first install there is nothing to wait for.
self.addEventListener('message', (event) => { if (event.data && event.data.type === 'SKIP_WAITING') self.skipWaiting() })

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    for (const name of await caches.keys()) if (!name.startsWith(VERSION)) await caches.delete(name)
    await self.clients.claim()
  })())
})

async function networkFirstPage(request) {
  const cache = await caches.open(PAGES)
  try {
    const fresh = await fetch(request)
    if (fresh && fresh.ok) await cache.put('/index.html', fresh.clone())
    return fresh
  } catch {
    const saved = await cache.match('/index.html')
    if (saved) return saved
    return new Response('Galla needs the internet the first time it opens. Connect once and it will then open without it.', { status: 503, headers: { 'Content-Type': 'text/plain; charset=utf-8' } })
  }
}

async function cacheFirst(request, name) {
  const cache = await caches.open(name)
  const saved = await cache.match(request)
  if (saved) return saved
  const fresh = await fetch(request)
  if (fresh && fresh.ok) await cache.put(request, fresh.clone())
  return fresh
}

async function showSavedThenRefresh(request) {
  const cache = await caches.open(FILES)
  const saved = await cache.match(request)
  const refresh = fetch(request).then((fresh) => { if (fresh && fresh.ok) cache.put(request, fresh.clone()); return fresh }).catch(() => null)
  return saved || (await refresh) || Response.error()
}

self.addEventListener('fetch', (event) => {
  const request = event.request
  if (request.method !== 'GET') return
  const url = new URL(request.url)
  if (url.origin !== self.location.origin) return
  if (url.pathname.startsWith('/api/') || url.pathname.startsWith('/api-docs/') || url.pathname === '/sw.js') return
  if (url.pathname.startsWith('/demo/')) return   // the demo videos are large and streamed in parts: the browser handles them itself
  if (request.mode === 'navigate') { event.respondWith(networkFirstPage(request)); return }
  if (url.pathname.startsWith('/assets/')) { event.respondWith(cacheFirst(request, ASSETS)); return }
  event.respondWith(showSavedThenRefresh(request))
})
