// Cloudflare Worker: serves the built web app (static assets) and forwards every /api/* request to the Galla API,
// so the browser only talks to one address (same origin: the sign-in cookie works, no CORS). API_ORIGIN is set in the Cloudflare dashboard.
interface Env { API_ORIGIN?: string; ASSETS: { fetch: (r: Request) => Promise<Response> } }

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const from = new URL(request.url)
    if (!from.pathname.startsWith('/api/')) return env.ASSETS.fetch(request)
    if (!env.API_ORIGIN) return new Response(JSON.stringify({ code: 'API_NOT_CONFIGURED', title: 'The API address is not set on this site.', status: 502 }), { status: 502, headers: { 'Content-Type': 'application/problem+json' } })
    const to = new URL(from.pathname + from.search, env.API_ORIGIN)
    const headers = new Headers(request.headers)
    headers.set('X-Forwarded-Host', from.host); headers.set('X-Forwarded-Proto', 'https')
    headers.delete('cf-connecting-ip')
    return fetch(new Request(to, { method: request.method, headers, redirect: 'manual', body: ['GET', 'HEAD'].includes(request.method) ? undefined : request.body }))
  },
}
