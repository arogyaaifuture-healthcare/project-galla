import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import WinBackTab from './WinBackTab'

const api = vi.fn()
vi.mock('../../lib/api', async (orig) => ({ ...(await orig<typeof import('../../lib/api')>()), api: (...a: unknown[]) => api(...a) }))
const rows = [{ id: 'c1', name: 'Ravi Kumar', phone: '9876500001', lastVisit: '2026-10-01', visits: 3, spend: '1200.00' }]

describe('WinBackTab', () => {
  beforeEach(() => { api.mockReset(); api.mockImplementation((p: string) => p === '/outlets' ? Promise.resolve([{ id: 'o1' }]) : p.startsWith('/customers/lapsed') ? Promise.resolve(rows) : Promise.resolve({ slug: 'spice', enabled: true })) })
  it('lists lapsed customers with a prefilled WhatsApp link and no automatic sending', async () => {
    render(<WinBackTab />)
    const a = await screen.findByRole('link', { name: 'WhatsApp Ravi Kumar' })
    const href = a.getAttribute('href') ?? ''
    expect(href).toContain('https://web.whatsapp.com/send?phone=919876500001'); expect(decodeURIComponent(href)).toContain('Hi Ravi, we miss you')
    await vi.waitFor(() => expect(decodeURIComponent(screen.getByRole('link', { name: 'WhatsApp Ravi Kumar' }).getAttribute('href') ?? '')).toContain('/order/spice'))
    expect(screen.getByText(/does not send anything for you/)).toBeInTheDocument()
  })
  it('asks the server again when the period changes', async () => {
    render(<WinBackTab />)
    await screen.findByText('Ravi Kumar'); await userEvent.selectOptions(screen.getByLabelText('Not seen for'), '90')
    expect(api).toHaveBeenCalledWith('/customers/lapsed?days=90')
  })
})
