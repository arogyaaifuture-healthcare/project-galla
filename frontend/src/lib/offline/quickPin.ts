import { offlineDb, type StaffEntry } from './db'

/** How many wrong PINs are allowed before the PIN stops working until the person signs in online with their password. */
export const MAX_WRONG_PINS = 5
/** PBKDF2 rounds. A placeholder value taken from current guidance; it must be re-checked before go-live. Tests lower it only through `setPinRounds`. */
let rounds = 600_000
export function setPinRounds(n: number): void { rounds = n }

const keyOf = (tenantId: string, userId: string) => `${tenantId}|${userId}`
const toHex = (b: ArrayBuffer | Uint8Array) => Array.from(new Uint8Array(b instanceof Uint8Array ? b.buffer.slice(b.byteOffset, b.byteOffset + b.byteLength) as ArrayBuffer : b), (x) => x.toString(16).padStart(2, '0')).join('')
const fromHex = (h: string) => new Uint8Array((h.match(/../g) ?? []).map((x) => parseInt(x, 16)))

async function derive(pin: string, salt: Uint8Array): Promise<string> {
  const base = await crypto.subtle.importKey('raw', new TextEncoder().encode(pin), 'PBKDF2', false, ['deriveBits'])
  const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: salt as BufferSource, iterations: rounds }, base, 256)
  return toHex(bits)
}
const same = (a: string, b: string) => { if (a.length !== b.length) return false; let d = 0; for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i); return d === 0 }

export const validPin = (pin: string) => /^\d{4,6}$/.test(pin)

/** Remembers a person who just signed in online. Signing in with the password also switches a locked-out PIN back on. */
export async function rememberStaff(tenantId: string, u: { id: string; name: string; role: string }): Promise<void> {
  try {
    const key = keyOf(tenantId, u.id); const old = await offlineDb.staff.get(key)
    await offlineDb.staff.put({ key, tenantId, userId: u.id, name: u.name, role: u.role, salt: old?.salt ?? null, hash: old?.hash ?? null, failures: 0, disabled: false, updatedAt: Date.now() })
  } catch { /* storage unavailable: quick PIN simply is not offered */ }
}

export async function listStaff(tenantId: string): Promise<StaffEntry[]> {
  try { return (await offlineDb.staff.where('tenantId').equals(tenantId).toArray()).sort((a, b) => a.name.localeCompare(b.name)) } catch { return [] }
}

export async function hasPin(tenantId: string, userId: string): Promise<boolean> {
  try { const e = await offlineDb.staff.get(keyOf(tenantId, userId)); return !!e?.hash && !e.disabled } catch { return false }
}

/** Sets or changes the PIN for a person this terminal has seen. Only a salted hash is saved. */
export async function setPin(tenantId: string, userId: string, pin: string): Promise<'ok' | 'invalid' | 'unknown'> {
  if (!validPin(pin)) return 'invalid'
  const e = await offlineDb.staff.get(keyOf(tenantId, userId)); if (!e) return 'unknown'
  const salt = crypto.getRandomValues(new Uint8Array(16))
  await offlineDb.staff.put({ ...e, salt: toHex(salt), hash: await derive(pin, salt), failures: 0, disabled: false, updatedAt: Date.now() })
  return 'ok'
}

export async function removePin(tenantId: string, userId: string): Promise<void> {
  const e = await offlineDb.staff.get(keyOf(tenantId, userId)); if (e) await offlineDb.staff.put({ ...e, salt: null, hash: null, failures: 0, updatedAt: Date.now() })
}

export type PinResult = { result: 'ok'; user: StaffEntry } | { result: 'wrong'; left: number } | { result: 'disabled' | 'none' }

/** Checks a PIN. The 5th wrong try switches the PIN off on this terminal until the person signs in online with their password. */
export async function checkPin(tenantId: string, userId: string, pin: string): Promise<PinResult> {
  const e = await offlineDb.staff.get(keyOf(tenantId, userId))
  if (!e || !e.hash || !e.salt) return { result: 'none' }
  if (e.disabled) return { result: 'disabled' }
  const ok = validPin(pin) && same(await derive(pin, fromHex(e.salt)), e.hash)
  if (ok) { const u = { ...e, failures: 0, updatedAt: Date.now() }; await offlineDb.staff.put(u); return { result: 'ok', user: u } }
  const failures = e.failures + 1; const disabled = failures >= MAX_WRONG_PINS
  await offlineDb.staff.put({ ...e, failures, disabled, updatedAt: Date.now() })
  return disabled ? { result: 'disabled' } : { result: 'wrong', left: MAX_WRONG_PINS - failures }
}

/** The server says these people may no longer sign in: their PIN is removed from this terminal. */
export async function dropStaff(tenantId: string, userIds: string[]): Promise<number> {
  let n = 0
  try {
    for (const id of userIds) { const e = await offlineDb.staff.get(keyOf(tenantId, id)); if (e) { await offlineDb.staff.delete(e.key); n++ } }
  } catch { /* nothing saved */ }
  return n
}
