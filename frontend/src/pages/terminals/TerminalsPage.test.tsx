import 'fake-indexeddb/auto'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { __setCaching, setToken } from '../../lib/api'
import { offlineDb } from '../../lib/offline/db'
import { clockOff, freeLetters, statusText, type TerminalRow } from './model'
import TerminalsPage from './TerminalsPage'

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
beforeEach(async () => { await offlineDb.terminal.clear(); __setCaching(false); setToken('t') })
afterEach(() => vi.restoreAllMocks())
const row = (o: Partial<TerminalRow> = {}): TerminalRow => ({ id: 'd1', outletId: 'o1', name: 'Counter 1', seriesCode: 'A', status: 'ACTIVE', pairedAt: '2026-12-01T10:00:00Z', timesPaired: 1, lastSeenAt: '2026-12-01T10:05:00Z', online: true, pendingCount: 0, lastReportedSeq: null, lastReportedFiscalYear: null, clockSkewSeconds: 2, appVersion: 'web', pairingExpiresAt: null, ...o })

type Sent = { url: string; method: string; body?: unknown }
function mock(state: { rows: TerminalRow[]; sent: Sent[]; failPair?: boolean; gaps?: unknown[]; settings?: { offlineEnabled: boolean; offlineMaxHours: number } }) {
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
    const url = String(u); const method = init?.method ?? 'GET'
    if (method !== 'GET') {
      state.sent.push({ url, method, body: init?.body ? JSON.parse(init.body as string) : undefined })
      if (url.endsWith('/offline-settings')) return json(JSON.parse(String(init?.body)))
      if (url.includes('/gaps/') && url.endsWith('/explain')) return new Response(null, { status: 204 })
      if (url.includes('/sync/final/')) return json({ results: [{ commandId: 'c1', result: 'APPLIED' }, { commandId: 'c2', result: 'REJECTED', error: 'MENU_ITEM_UNKNOWN' }] })
      if (url.endsWith('/devices/pair')) return state.failPair ? json({ code: 'PAIRING_CODE_INVALID', detail: 'That code is not correct, was already used, or has expired. Ask the owner for a new one.' }, 422) : json({ deviceId: 'd9', outletId: 'o1', name: 'Counter 9', seriesCode: 'D', deviceKey: 'galla_dev_k' })
      if (url.endsWith('/devices')) return json({ id: 'dn', name: 'Counter 2', seriesCode: 'C', pairingCode: 'ABCDE-FGHJK', pairingExpiresAt: '2026-12-01T10:30:00Z' }, 201)
      if (url.endsWith('/pairing-code')) return json({ pairingCode: 'QRSTU-VWXYZ', pairingExpiresAt: '2026-12-01T10:30:00Z' })
      return json({})
    }
    if (url.endsWith('/offline-settings')) return json(state.settings ?? { offlineEnabled: true, offlineMaxHours: 72 })
    if (url.includes('/sync/gaps')) return json(state.gaps ?? [])
    if (url.includes('/devices')) return json(state.rows)
    if (url.includes('/outlets')) return json([{ id: 'o1', name: 'Spice' }])
    return json([])
  })
}

describe('terminal helpers', () => {
  it('offers only free letters, never B, and never a used one (even switched off)', () => {
    expect(freeLetters([])).not.toContain('B'); expect(freeLetters([])[0]).toBe('A')
    expect(freeLetters([row(), row({ id: 'x', seriesCode: 'C', status: 'REVOKED' })]).slice(0, 2)).toEqual(['D', 'E'])
  })
  it('describes status and a wrong clock', () => {
    expect(statusText(row()).text).toBe('Online'); expect(statusText(row({ online: false })).text).toBe('Not seen lately')
    expect(statusText(row({ status: 'PENDING' })).text).toBe('Waiting to be paired'); expect(statusText(row({ status: 'REVOKED' })).text).toBe('Switched off')
    expect(clockOff(row({ clockSkewSeconds: 400 }))).toBe(true); expect(clockOff(row({ clockSkewSeconds: -30 }))).toBe(false); expect(clockOff(row({ clockSkewSeconds: null }))).toBe(false)
  })
})

describe('Terminals page', () => {
  it('lists counters with status, and warns about a wrong clock', async () => {
    mock({ rows: [row(), row({ id: 'd2', name: 'Counter 2', seriesCode: 'C', status: 'PENDING', online: false, pairingExpiresAt: '2026-12-01T10:30:00Z' }), row({ id: 'd3', name: 'Old', seriesCode: 'D', status: 'REVOKED' }), row({ id: 'd4', name: 'Bar', seriesCode: 'E', clockSkewSeconds: 900 })], sent: [] })
    render(<TerminalsPage isOwner tenantId="t1" />)
    expect(await screen.findByText('Counter 1')).toBeInTheDocument()
    expect(screen.getByText('Waiting to be paired')).toBeInTheDocument(); expect(screen.getByText('Switched off')).toBeInTheDocument()
    expect(screen.getByText(/clock on this counter is wrong by 15 minutes/)).toBeInTheDocument()
  })
  it('adds a counter and shows the pairing code once', async () => {
    const state = { rows: [row()], sent: [] as Sent[] }; mock(state); render(<TerminalsPage isOwner tenantId="t1" />)
    const form = await screen.findByRole('form', { name: 'Add counter' }); await screen.findByText('Counter 1')
    await userEvent.type(within(form).getByLabelText('Name'), 'Counter 2')
    await userEvent.click(within(form).getByRole('button', { name: 'Add counter' }))
    expect(await screen.findByText('ABCDE-FGHJK')).toBeInTheDocument()
    expect(state.sent[0].body).toEqual({ outletId: 'o1', name: 'Counter 2', seriesCode: 'C' })   // A is taken, B is never offered
    await userEvent.click(screen.getByRole('button', { name: 'Done' })); expect(screen.queryByText('ABCDE-FGHJK')).toBeNull()
  })
  it('switches a counter off only after confirmation', async () => {
    const state = { rows: [row()], sent: [] as Sent[] }; mock(state); const c = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    render(<TerminalsPage isOwner tenantId="t1" />); await screen.findByText('Counter 1')
    await userEvent.click(screen.getByRole('button', { name: 'Switch off' })); expect(state.sent).toHaveLength(0)
    await userEvent.click(screen.getByRole('button', { name: 'Switch off' }))
    expect(await screen.findByText('Counter 1 is switched off.')).toBeInTheDocument(); expect(state.sent[0].url).toContain('/devices/d1/revoke'); expect(c).toHaveBeenCalledTimes(2)
  })
  it('gives a new pairing code to pair again', async () => {
    const state = { rows: [row()], sent: [] as Sent[] }; mock(state); render(<TerminalsPage isOwner tenantId="t1" />); await screen.findByText('Counter 1')
    await userEvent.click(screen.getByRole('button', { name: 'Pair again' })); expect(await screen.findByText('QRSTU-VWXYZ')).toBeInTheDocument()
  })
  it('a manager can look but not add, switch off or re-pair', async () => {
    mock({ rows: [row()], sent: [] }); render(<TerminalsPage isOwner={false} tenantId="t1" />); await screen.findByText('Counter 1')
    expect(screen.queryByRole('form', { name: 'Add counter' })).toBeNull(); expect(screen.queryByRole('button', { name: 'Switch off' })).toBeNull()
  })
  it('pairs this device with a typed code and can remove the pairing', async () => {
    const state = { rows: [], sent: [] as Sent[] }; mock(state); vi.spyOn(window, 'confirm').mockReturnValue(true); render(<TerminalsPage isOwner tenantId="t1" />)
    const form = await screen.findByRole('form', { name: 'Pair this device' }); const btn = within(form).getByRole('button', { name: 'Pair this device' }); expect(btn).toBeDisabled()
    await userEvent.type(within(form).getByLabelText('Pairing code'), 'ABCDE-FGHJK'); await userEvent.click(btn)
    expect(await screen.findByText('This device is now Counter 9.')).toBeInTheDocument(); expect((await offlineDb.terminal.get('this'))?.deviceKey).toBe('galla_dev_k')
    await userEvent.click(screen.getByRole('button', { name: 'Remove pairing from this device' }))
    expect(await screen.findByText('This device is no longer paired.')).toBeInTheDocument(); expect(await offlineDb.terminal.get('this')).toBeUndefined()
  })
  it('says plainly when the code is wrong', async () => {
    mock({ rows: [], sent: [], failPair: true }); render(<TerminalsPage isOwner tenantId="t1" />)
    const form = await screen.findByRole('form', { name: 'Pair this device' })
    await userEvent.type(within(form).getByLabelText('Pairing code'), 'WRONGCODE12'); await userEvent.click(within(form).getByRole('button', { name: 'Pair this device' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('not correct')
  })
  it('shows the offline rules and lets only the owner change them', async () => {
    const state = { rows: [row()], sent: [] as Sent[] }; mock(state); render(<TerminalsPage isOwner tenantId="t1" />)
    const card = await screen.findByRole('region', { name: 'Offline billing settings' }); const hours = await within(card).findByLabelText(/Longest time/)
    expect(hours).toHaveValue('72'); await userEvent.clear(hours); await userEvent.type(hours, '48'); await userEvent.click(within(card).getByRole('button', { name: 'Save' }))
    expect(await within(card).findByText(/Saved/)).toBeInTheDocument(); expect(state.sent.find((x) => x.url.endsWith('/offline-settings'))).toMatchObject({ method: 'PUT', body: { offlineEnabled: true, offlineMaxHours: 48 } })
  })
  it('refuses hours outside 1 to 720 before asking the server', async () => {
    const state = { rows: [row()], sent: [] as Sent[] }; mock(state); render(<TerminalsPage isOwner tenantId="t1" />)
    const card = await screen.findByRole('region', { name: 'Offline billing settings' }); const hours = await within(card).findByLabelText(/Longest time/)
    await userEvent.clear(hours); await userEvent.type(hours, '900'); await userEvent.click(within(card).getByRole('button', { name: 'Save' }))
    expect(await within(card).findByRole('alert')).toHaveTextContent('1 to 720'); expect(state.sent).toHaveLength(0)
  })
  it('a manager sees the rules but cannot change them', async () => {
    mock({ rows: [row()], sent: [] }); render(<TerminalsPage isOwner={false} tenantId="t1" />)
    const card = await screen.findByRole('region', { name: 'Offline billing settings' }); expect(await within(card).findByLabelText(/Longest time/)).toBeDisabled(); expect(within(card).queryByRole('button', { name: 'Save' })).toBeNull()
  })
  it('lists missing bill numbers and lets the owner explain one', async () => {
    const state = { rows: [row()], sent: [] as Sent[], gaps: [{ id: 'g1', deviceName: 'Counter 1', series: 'C', fiscalYear: '2026-27', fromSeq: 3, toSeq: 12, cause: 'STORAGE_LOST', status: 'OPEN', explanation: null, detectedAt: '2026-12-01T10:00:00Z' }] }
    mock(state); vi.spyOn(window, 'prompt').mockReturnValue('Browser data was cleared on that counter'); render(<TerminalsPage isOwner tenantId="t1" />)
    const card = await screen.findByRole('region', { name: 'Missing bill numbers' }); expect(await within(card).findByText(/C-2026-27-000003 to 000012/)).toBeInTheDocument(); expect(within(card).getByText(/lost its saved data/)).toBeInTheDocument()
    await userEvent.click(within(card).getByRole('button', { name: 'Explain' }))
    await vi.waitFor(() => expect(state.sent.find((x) => x.url.endsWith('/gaps/g1/explain'))?.body).toEqual({ explanation: 'Browser data was cleared on that counter' }))
  })
  it('a manager cannot explain a gap', async () => {
    mock({ rows: [row()], sent: [], gaps: [{ id: 'g1', deviceName: 'C1', series: 'C', fiscalYear: '2026-27', fromSeq: 3, toSeq: 3, cause: 'SEQUENCE_JUMP', status: 'OPEN', explanation: null, detectedAt: '2026-12-01T10:00:00Z' }] }); render(<TerminalsPage isOwner={false} tenantId="t1" />)
    const card = await screen.findByRole('region', { name: 'Missing bill numbers' }); expect(await within(card).findByText(/owner needs to explain/)).toBeInTheDocument(); expect(within(card).queryByRole('button', { name: 'Explain' })).toBeNull()
  })
  it('imports the unsent-orders file of a switched-off counter and reports what was refused', async () => {
    const state = { rows: [row({ id: 'd3', name: 'Old', seriesCode: 'D', status: 'REVOKED' })], sent: [] as Sent[] }; mock(state); render(<TerminalsPage isOwner tenantId="t1" />); await screen.findByText('Old')
    const file = new File([JSON.stringify({ app: 'galla', kind: 'unsynced-orders', orders: [{ id: 'a' }, { id: 'b' }] })], 'x.json', { type: 'application/json' })
    await userEvent.upload(screen.getByLabelText('Import unsent orders file'), file)
    expect(await screen.findByText(/1 order taken in from Old\. 1 not accepted: An item on this order no longer exists/)).toBeInTheDocument()
    expect(state.sent.find((x) => x.url.endsWith('/sync/final/d3'))?.body).toEqual({ orders: [{ id: 'a' }, { id: 'b' }] })
  })
  it('refuses a file that is not an unsent-orders file', async () => {
    mock({ rows: [row({ id: 'd3', name: 'Old', seriesCode: 'D', status: 'REVOKED' })], sent: [] }); render(<TerminalsPage isOwner tenantId="t1" />); await screen.findByText('Old')
    await userEvent.upload(screen.getByLabelText('Import unsent orders file'), new File(['{"hello":1}'], 'x.json', { type: 'application/json' }))
    expect(await screen.findByText('That file is not a Galla unsent-orders file.')).toBeInTheDocument()
  })
})
