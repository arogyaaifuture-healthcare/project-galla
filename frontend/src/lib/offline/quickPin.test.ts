import 'fake-indexeddb/auto'
import { beforeEach, describe, expect, it } from 'vitest'
import { offlineDb } from './db'
import { checkPin, dropStaff, hasPin, listStaff, rememberStaff, setPin, setPinRounds, validPin } from './quickPin'

const T = 'tenant-1'
const raj = { id: 'u1', name: 'Raj', role: 'CASHIER' }

describe('quick PIN', () => {
  beforeEach(async () => { setPinRounds(1000); await offlineDb.staff.clear() })

  it('accepts only 4 to 6 digits', () => { expect(['1234', '123456'].every(validPin)).toBe(true); expect(['123', '1234567', 'abcd', '12 34', ''].some(validPin)).toBe(false) })

  it('saves only a salted hash and accepts the right PIN', async () => {
    await rememberStaff(T, raj); expect(await setPin(T, 'u1', '4821')).toBe('ok')
    const row = (await listStaff(T))[0]; expect(row.hash).toMatch(/^[0-9a-f]{64}$/); expect(JSON.stringify(row)).not.toContain('4821')
    const r = await checkPin(T, 'u1', '4821'); expect(r.result).toBe('ok')
  })

  it('same PIN for two people gives different hashes (salted)', async () => {
    await rememberStaff(T, raj); await rememberStaff(T, { id: 'u2', name: 'Sita', role: 'CASHIER' })
    await setPin(T, 'u1', '1111'); await setPin(T, 'u2', '1111')
    const [a, b] = await listStaff(T); expect(a.hash).not.toBe(b.hash)
  })

  it('refuses a PIN for a person this terminal has not seen, or a bad PIN', async () => {
    expect(await setPin(T, 'nobody', '1234')).toBe('unknown'); await rememberStaff(T, raj); expect(await setPin(T, 'u1', '12')).toBe('invalid')
  })

  it('counts down wrong tries and switches the PIN off on the 5th', async () => {
    await rememberStaff(T, raj); await setPin(T, 'u1', '4821')
    expect(await checkPin(T, 'u1', '0000')).toEqual({ result: 'wrong', left: 4 })
    for (let i = 0; i < 3; i++) await checkPin(T, 'u1', '0000')
    expect(await checkPin(T, 'u1', '0000')).toEqual({ result: 'disabled' })
    expect(await checkPin(T, 'u1', '4821')).toEqual({ result: 'disabled' })   // even the right PIN is refused now
    expect(await hasPin(T, 'u1')).toBe(false)
  })

  it('a correct PIN resets the wrong-try count', async () => {
    await rememberStaff(T, raj); await setPin(T, 'u1', '4821')
    await checkPin(T, 'u1', '0000'); await checkPin(T, 'u1', '4821')
    expect(await checkPin(T, 'u1', '0000')).toEqual({ result: 'wrong', left: 4 })
  })

  it('signing in online with the password switches a locked PIN back on', async () => {
    await rememberStaff(T, raj); await setPin(T, 'u1', '4821'); for (let i = 0; i < 5; i++) await checkPin(T, 'u1', '0000')
    await rememberStaff(T, raj); expect((await checkPin(T, 'u1', '4821')).result).toBe('ok')
  })

  it('says none when no PIN was set, and drops people the server disabled', async () => {
    await rememberStaff(T, raj); expect(await checkPin(T, 'u1', '4821')).toEqual({ result: 'none' })
    await setPin(T, 'u1', '4821'); expect(await dropStaff(T, ['u1', 'ghost'])).toBe(1); expect(await listStaff(T)).toHaveLength(0)
  })

  it('keeps restaurants apart', async () => {
    await rememberStaff(T, raj); expect(await listStaff('other')).toHaveLength(0)
  })
})
