// Cloudflare Pages Function: forwards every /api/* request to the Galla API so the browser only ever talks to galla.org.in
// (same origin: the sign-in cookie works and no CORS is needed). API_ORIGIN is a Pages setting, e.g. https://galla-api.example.com
interface Env { API_ORIGIN?: string }

export const onRequest = async ({ request, env }: { request: Request; env: Env }): Promise<Response> => {
  if (!env.API_ORIGIN) return new Response(JSON.stringify({ code: 'API_NOT_CONFIGURED', title: 'The API address is not set on this site.', status: 502 }), { status: 502, headers: { 'Content-Type': 'application/problem+json' } })
  const from = new URL(request.url)
  const to = new URL(from.pathname + from.search, env.API_ORIGIN)
  const headers = new Headers(request.headers)
  headers.set('X-Forwarded-Host', from.host); headers.set('X-Forwarded-Proto', 'https')
  headers.delete('cf-connecting-ip')
  const init: RequestInit = { method: request.method, headers, redirect: 'manual', body: ['GET', 'HEAD'].includes(request.method) ? undefined : request.body }
  return fetch(new Request(to, init))
}
