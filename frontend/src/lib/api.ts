export type User = { id: string; tenantId: string; name: string; email: string; role: string; mustChangePassword?: boolean }
export type Session = { accessToken: string; expiresInSeconds: number; user: User }
import { chosenFirst } from './outlet'
import { isSavable, saveCopy, savedCopy, SAVED_EVENT, LIVE_EVENT } from './offline/snapshot'
/** Lets the offline engines answer for orders made on a paired terminal (see offline/gateway.ts). Registered by the app; the API layer itself knows nothing about them. */
export const LOCAL_NOT_HANDLED = Symbol('galla.local.not-handled')
export type LocalHandler = {
  /** True when this request is about an order or bill that exists only on this terminal so far (so the server cannot answer it, even with internet). */
  claims(path: string, init: RequestInit): Promise<boolean>
  /** Answers the request from this terminal. `offline` is true when the internet could not be reached. Returns LOCAL_NOT_HANDLED when it is not for the terminal. */
  handle(path: string, init: RequestInit, offline: boolean): Promise<unknown>
  /** Adds what happened on this terminal to a saved copy of a screen's data (e.g. which tables have a running order). */
  overlay(path: string, data: unknown): Promise<unknown>
}
let local: LocalHandler | null = null
export const setLocalHandler = (h: LocalHandler | null) => { local = h }

export class ApiError extends Error {
  status: number
  code: string
  details: { field: string; message: string }[]
  constructor(status: number, code: string, message: string, details: { field: string; message: string }[] = []) {
    super(message); this.status = status; this.code = code; this.details = details
  }
}
let token: string | null = null
export const setToken = (t: string | null) => { if (t !== token) cache.clear(); token = t }

/** Short-lived GET cache for slow-changing reference data (outlet, areas, tax, setup). Switching tabs then shows data at once instead of "Loading…".
 *  Any successful change (POST/PUT/PATCH/DELETE) empties it, so a user always sees their own edits. Live data (orders, tables, menu availability, kitchen, reports, day close, subscription) is never cached, because other devices change it. */
const CACHEABLE = ['/outlets', '/floor/areas', '/tax-profiles', '/stations', '/billing-settings', '/payment-accounts', '/users']
const TTL_MS = 60_000
const cache = new Map<string, { at: number; value: Promise<unknown>; checking: boolean }>()
let caching = import.meta.env.MODE !== 'test'
export const __setCaching = (on: boolean) => { caching = on; cache.clear() }
const cacheable = (path: string) => CACHEABLE.some((p) => path === p || path.startsWith(p))
// The refresh cookie is HttpOnly, so the page cannot see it. A harmless hint says whether trying is worthwhile,
// which avoids a pointless 401 (and a console error) on every first visit.
const HINT = 'galla_has_session'
export const hasSessionHint = () => { try { return localStorage.getItem(HINT) === '1' } catch { return false } }
export const setSessionHint = (on: boolean) => { try { on ? localStorage.setItem(HINT, '1') : localStorage.removeItem(HINT) } catch { /* private mode */ } }
const BASE = import.meta.env.VITE_API_URL ?? ''
/** A server-relative path such as a picture link, made absolute when the API lives on another address. */
export const assetUrl = (path: string) => BASE + path

const send = (path: string, init: RequestInit) => fetch(BASE + '/api/v1' + path, {
  credentials: 'same-origin', ...init,
  headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}), ...init.headers },
})

let refreshing: Promise<Session | null> | null = null
/** Trades the HttpOnly refresh cookie for a new access token. One call at a time: parallel 401s share it,
 *  because the server rotates the cookie and a second concurrent use would look like token theft. */
export function refreshSession(): Promise<Session | null> {
  if (!refreshing) {
    refreshing = fetch(BASE + '/api/v1/auth/refresh', { method: 'POST', credentials: 'same-origin' })
      .then(async (r) => { if (!r.ok) { setSessionHint(false); return null } const s = (await r.json()) as Session; token = s.accessToken; return s })
      .catch(() => null)
      .finally(() => { refreshing = null })
  }
  return refreshing
}
/** A fresh random key per user action: a double-click or retry of the same action replays instead of repeating (server stores successes only). */
export const newIdempotencyKey = () => (globalThis.crypto?.randomUUID?.() ?? `k-${Date.now()}-${Math.random().toString(36).slice(2)}`)
export async function logoutSession() { setSessionHint(false); try { await fetch(BASE + '/api/v1/auth/logout', { method: 'POST', credentials: 'same-origin' }) } catch { /* offline: cookie expires on its own */ } }

export function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const p = apiCore<T>(path, init)
  return path === '/outlets' && (!init.method || init.method === 'GET') ? p.then((v) => chosenFirst(v as unknown as { id: string }[]) as unknown as T) : p
}
function apiCore<T>(path: string, init: RequestInit): Promise<T> {
  const get = !init.method || init.method === 'GET'
  if (!get) return call<T>(path, init).then((v) => { cache.clear(); return v })
  if (!caching || !cacheable(path)) return call<T>(path, init)
  const hit = cache.get(path)
  if (hit && Date.now() - hit.at < TTL_MS) {
    // Show the cached data at once, but quietly re-check with the server: a signed-out, disabled or locked-out user is still noticed straight away.
    if (!hit.checking) {
      hit.checking = true
      call<unknown>(path, init).then((v) => { if (cache.get(path) === hit) cache.set(path, { at: Date.now(), value: Promise.resolve(v), checking: false }) }, () => { if (cache.get(path) === hit) cache.delete(path) })
    }
    return (hit.value as Promise<T>).then((v) => (v === undefined ? v : (structuredClone(v) as T)))
  }
  const value = call<T>(path, init)
  cache.set(path, { at: Date.now(), value, checking: false })
  value.catch(() => { if (cache.get(path)?.value === value) cache.delete(path) })   // never keep a failure
  return value.then((v) => (v === undefined ? v : (structuredClone(v) as T)))
}

async function call<T>(path: string, init: RequestInit): Promise<T> {
  if (local && await local.claims(path, init)) { const r = await local.handle(path, init, false); if (r !== LOCAL_NOT_HANDLED) return r as T }
  let res: Response
  try {
    res = await send(path, init)
    if (res.status === 401 && token && (!path.startsWith('/auth/') || path === '/auth/change-password') && !path.startsWith('/platform/')) {
      const s = await refreshSession()
      if (s) res = await send(path, init)
      else window.dispatchEvent(new CustomEvent('galla:expired'))
    }
  } catch {
    // The internet is down. Reference data (menu, tables, settings) is answered from the copy saved on this terminal.
    if ((!init.method || init.method === 'GET') && isSavable(path)) {
      const saved = await savedCopy<T>(path)
      if (saved) { window.dispatchEvent(new CustomEvent(SAVED_EVENT, { detail: { savedAt: saved.savedAt } })); return (local ? await local.overlay(path, saved.data) : saved.data) as T }
    }
    if (local) { const r = await local.handle(path, init, true); if (r !== LOCAL_NOT_HANDLED) return r as T }
    throw new ApiError(0, 'NETWORK', 'Cannot reach the server. Check your internet and try again.')
  }
  if (res.status === 402) window.dispatchEvent(new CustomEvent('galla:inactive'))
  if (res.ok) {
    const text = await res.text(); const data = (text ? JSON.parse(text) : undefined) as T // some endpoints answer 200 with no body
    if (!init.method || init.method === 'GET') { window.dispatchEvent(new CustomEvent(LIVE_EVENT)); if (isSavable(path)) void saveCopy(path, data) }
    return data
  }
  let b: { code?: string; detail?: string; message?: string; fieldErrors?: { field: string; message: string }[]; details?: { field: string; message: string }[] } = {}
  try { b = await res.json() } catch { /* non-JSON error body */ }
  const plain = res.status === 413 ? 'That file is too big to send. Please use a smaller one.'
    : res.status >= 500 && !b.detail && !b.message ? `The server did not answer properly (error ${res.status}). Please try again in a minute. If it keeps happening, tell support this number: ${res.status}.`
    : 'Something went wrong. Please try again.'
  throw new ApiError(res.status, b.code ?? 'ERROR', b.detail ?? b.message ?? plain, b.fieldErrors ?? b.details ?? [])
}

/** Downloads a file (e.g. a CSV export) with the same sign-in and refresh handling as `api`. */
export async function apiBlob(path: string): Promise<Blob> {
  let res: Response
  try {
    res = await send(path, {})
    if (res.status === 401 && token) { const s = await refreshSession(); if (s) res = await send(path, {}) }
  } catch {
    throw new ApiError(0, 'NETWORK', 'Cannot reach the server. Check your internet and try again.')
  }
  if (!res.ok) throw new ApiError(res.status, 'EXPORT', 'Could not download the file.')
  return res.blob()
}
