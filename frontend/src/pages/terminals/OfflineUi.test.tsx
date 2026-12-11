import 'fake-indexeddb/auto'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { offlineDb } from '../../lib/offline/db'
import { checkPin, listStaff, rememberStaff, setPin, setPinRounds } from '../../lib/offline/quickPin'
import { OfflineCard, SignOutConfirm, SyncBanner } from './OfflineUi'
import type { OfflineSupport } from './useOfflineSupport'

const terminal = { key: 'this' as const, tenantId: 't1', deviceId: 'd1', outletId: 'o1', name: 'Counter 1', seriesCode: 'C', deviceKey: 'k', pairedAt: 1 }
const support = (o: Partial<OfflineSupport> = {}): OfflineSupport => ({
  terminal, summary: { pending: 0, parked: 0, synced: 0, lastError: null, nextTryAt: null, oldestAt: null }, lock: 'OK', maxHours: 72, offline: false, sendNow: vi.fn(async () => undefined),
  acting: null, actAs: vi.fn(), idleLocked: false, unlock: vi.fn(), pinChanged: vi.fn(), pinVersion: 0, protection: 'protected', role: 'CASHIER', signedInUserId: 'u1', ...o })
beforeEach(async () => { setPinRounds(1000); await offlineDb.staff.clear(); await offlineDb.log.clear() })

describe('queue age on the banner', () => {
  const hours = (h: number) => Date.now() - h * 3_600_000
  it('stays quiet when all is sent', () => { const { container } = render(<SyncBanner o={support()} />); expect(container).toBeEmptyDOMElement() })
  it('is plain for a fresh queue, amber after an hour, red after twelve', () => {
    const view = (h: number) => render(<SyncBanner o={support({ summary: { pending: 2, parked: 0, synced: 0, lastError: null, nextTryAt: null, oldestAt: hours(h) } })} />)
    const a = view(0.2); expect(a.container.querySelector('[data-age="fresh"]')).not.toBeNull(); a.unmount()
    const b = view(2); expect(b.container.querySelector('[data-age="amber"]')).toHaveTextContent('more than an hour'); b.unmount()
    const c = view(13); expect(c.container.querySelector('[data-age="red"]')).toHaveTextContent('more than 12 hours')
  })
})

describe('switching cashier with a quick PIN', () => {
  async function people() {
    await rememberStaff('t1', { id: 'u1', name: 'Raj', role: 'CASHIER' }); await rememberStaff('t1', { id: 'u2', name: 'Sita', role: 'MANAGER' })
    await setPin('t1', 'u1', '1111'); await setPin('t1', 'u2', '2222')
  }
  it('is offered only offline, and a right PIN switches', async () => {
    await people(); const o = support({ offline: true }); render(<SyncBanner o={o} />)
    await userEvent.click(screen.getByRole('button', { name: 'Switch cashier' }))
    const d = await screen.findByRole('dialog', { name: 'Switch cashier' }); await within(d).findByRole('option', { name: /Sita/ })
    await userEvent.selectOptions(within(d).getByLabelText('Who is working'), 'u2'); await userEvent.type(within(d).getByLabelText('PIN'), '2222'); await userEvent.click(within(d).getByRole('button', { name: 'Continue' }))
    await vi.waitFor(() => expect(o.unlock).toHaveBeenCalledWith(expect.objectContaining({ userId: 'u2', name: 'Sita' })))
  })
  it('says how many tries are left, and that the PIN is off after the 5th', async () => {
    await people(); const o = support({ offline: true }); render(<SyncBanner o={o} />)
    await userEvent.click(screen.getByRole('button', { name: 'Switch cashier' })); const d = await screen.findByRole('dialog'); await within(d).findByRole('option', { name: /Raj/ })
    const go = async () => { await userEvent.type(within(d).getByLabelText('PIN'), '9999'); await userEvent.click(within(d).getByRole('button', { name: 'Continue' })) }
    await go(); expect(await within(d).findByText(/4 tries left/)).toBeInTheDocument()
    for (let i = 0; i < 3; i++) await go()
    await go(); expect(await within(d).findByText(/switched off after too many wrong tries/)).toBeInTheDocument()
    expect(o.unlock).not.toHaveBeenCalled(); expect((await checkPin('t1', 'u1', '1111')).result).toBe('disabled'); expect(o.pinChanged).toHaveBeenCalled()
  })
  it('a locked counter cannot be dismissed, and says so when no PIN exists', async () => {
    render(<SyncBanner o={support({ offline: true, idleLocked: true })} />)
    const d = await screen.findByRole('dialog', { name: 'Counter locked' }); expect(within(d).getByText(/not used for 10 minutes/)).toBeInTheDocument(); expect(within(d).getByText(/No quick PIN is set/)).toBeInTheDocument()
    expect(within(d).queryByRole('button', { name: 'Cancel' })).toBeNull()
  })
})

describe('setting a PIN in settings', () => {
  it('saves a matching 4 to 6 digit PIN as a hash and refuses a mismatch', async () => {
    await rememberStaff('t1', { id: 'u1', name: 'Raj', role: 'CASHIER' }); const o = support(); render(<OfflineCard o={o} />)
    const form = screen.getByRole('form', { name: 'Quick PIN' })
    await userEvent.type(within(form).getByLabelText('New PIN'), '4821'); await userEvent.type(within(form).getByLabelText('Type it again'), '4822'); await userEvent.click(within(form).getByRole('button', { name: 'Save PIN' }))
    expect(await within(form).findByText('The two PINs are not the same.')).toBeInTheDocument(); expect((await listStaff('t1'))[0].hash).toBeNull()
    await userEvent.clear(within(form).getByLabelText('Type it again')); await userEvent.type(within(form).getByLabelText('Type it again'), '4821'); await userEvent.click(within(form).getByRole('button', { name: 'Save PIN' }))
    expect(await within(form).findByText('PIN saved on this counter.')).toBeInTheDocument(); expect((await listStaff('t1'))[0].hash).toMatch(/^[0-9a-f]{64}$/); expect(o.pinChanged).toHaveBeenCalled()
  })
  it('warns when the browser may clear saved data', () => {
    render(<OfflineCard o={support({ protection: 'not-protected' })} />); expect(screen.getByRole('note')).toHaveTextContent('may clear the saved data')
  })
})

describe('signing out with unsent orders', () => {
  const waiting = { pending: 3, parked: 0, synced: 0, lastError: null, nextTryAt: null, oldestAt: null }
  it('a cashier can only send, or stay', () => {
    render(<SignOutConfirm o={support({ summary: waiting })} canForce={false} onCancel={vi.fn()} onSignOut={vi.fn()} />)
    expect(screen.getByText(/3 orders are still on this counter/)).toBeInTheDocument(); expect(screen.queryByRole('button', { name: /sign out/i })).toBeNull(); expect(screen.getByText(/Only the owner or a manager/)).toBeInTheDocument()
  })
  it('an owner can download them and sign out', async () => {
    const out = vi.fn(); render(<SignOutConfirm o={support({ summary: waiting })} canForce onCancel={vi.fn()} onSignOut={out} />)
    expect(screen.getByRole('button', { name: 'Download them and sign out' })).toBeEnabled()
  })
  it('send now is off while there is no internet', () => {
    render(<SignOutConfirm o={support({ summary: waiting, offline: true })} canForce onCancel={vi.fn()} onSignOut={vi.fn()} />)
    expect(screen.getByRole('button', { name: 'Send now' })).toBeDisabled(); expect(screen.getByText(/no internet right now/)).toBeInTheDocument()
  })
})


