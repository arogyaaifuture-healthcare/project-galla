import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import OwnerAlertsPage from './OwnerAlertsPage'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())
const settings = { alertsEnabled: false, digestEnabled: false, digestHour: 23, voidEnabled: true, voidAmount: '500', discountEnabled: true, discountPercent: '25', refundEnabled: true, refundAmount: '500', cashEnabled: true, cashDifference: '100' }
const people = [
  { userId: 'u1', name: 'Asha', role: 'OWNER', email: 'asha@x.in', emailOn: false, whatsappOn: false, consent: false, hasPhone: true, phoneMasked: '+91••••10' },
  { userId: 'u2', name: 'Ravi', role: 'MANAGER', email: 'ravi@x.in', emailOn: false, whatsappOn: false, consent: false, hasPhone: false, phoneMasked: '' }]
function mock(connected: boolean, calls: [string, unknown][] = []) {
  return vi.spyOn(lib, 'api').mockImplementation(async (path: string, init?: RequestInit) => {
    calls.push([path, init?.body ? JSON.parse(String(init.body)) : undefined])
    if (path === '/outlets') return [{ id: 'o1' }] as never
    if (path.startsWith('/owner-alerts/settings')) return { settings, whatsappConnected: connected, whatsappTemplates: connected } as never
    if (path === '/owner-alerts/recipients') return { configured: false, whatsappConnected: connected, whatsappTemplates: connected, people } as never
    if (path === '/owner-alerts/log') return [{ kind: 'VOID', summary: 'Bill B-1 for ₹600 was voided', at: '2026-12-19T10:00:00Z' }] as never
    if (path.startsWith('/owner-alerts/test')) return { emails: 1, whatsapp: 0, note: 'Test email queued.' } as never
    return {} as never
  })
}

describe('OwnerAlertsPage', () => {
  it('says plainly when WhatsApp is not connected and lists recent alerts', async () => {
    mock(false)
    render(<OwnerAlertsPage isOwner />)
    expect(await screen.findByText(/WhatsApp messages start once Galla is connected/)).toBeInTheDocument()
    expect(screen.getByText('Bill B-1 for ₹600 was voided')).toBeInTheDocument()
    expect(screen.getByLabelText('Summary time')).toBeDisabled()                       // alerts are off, so the rules are locked
  })
  it('asks for agreement before WhatsApp, needs a phone number, and saves settings and people', async () => {
    const calls: [string, unknown][] = []; mock(true, calls)
    render(<OwnerAlertsPage isOwner />)
    await userEvent.click(await screen.findByLabelText(/Send me alerts and the daily summary/))
    await userEvent.click(screen.getByLabelText('Email Asha'))
    await userEvent.click(screen.getByLabelText('WhatsApp Asha'))
    expect(screen.getByLabelText('Asha agrees to WhatsApp messages')).not.toBeChecked()
    await userEvent.click(screen.getByLabelText('Asha agrees to WhatsApp messages'))
    expect(screen.getByText('Add a mobile number in Staff first')).toBeInTheDocument()   // Ravi has no number
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('Saved.')).toBeInTheDocument()
    const put = calls.find(([p, b]) => p === '/owner-alerts/recipients' && b)!
    expect(put[1]).toEqual({ people: [{ userId: 'u1', emailOn: true, whatsappOn: true, consent: true }] })
    expect((calls.find(([p, b]) => p.startsWith('/owner-alerts/settings') && b)![1] as { alertsEnabled: boolean }).alertsEnabled).toBe(true)
  })
  it('lets a manager look but not change, and sends a test', async () => {
    mock(true)
    const { unmount } = render(<OwnerAlertsPage isOwner={false} />)
    expect(await screen.findByText('Only the owner can change these settings.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save' })).toBeNull()
    unmount()
    render(<OwnerAlertsPage isOwner />)
    await userEvent.click(await screen.findByRole('button', { name: 'Send me a test' }))
    expect(await screen.findByText('Test email queued.')).toBeInTheDocument()
  })
})
