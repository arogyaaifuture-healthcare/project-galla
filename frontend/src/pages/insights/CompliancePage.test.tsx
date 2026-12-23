import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import CompliancePage from './CompliancePage'
import { ApiError } from '../../lib/api'

const api = vi.fn()
vi.mock('../../lib/api', async (orig) => ({ ...(await orig<typeof import('../../lib/api')>()), api: (...a: unknown[]) => api(...a) }))
const today = { date: '2026-12-23', tasks: [
  { id: 't1', name: 'Fridge temperature', kind: 'TEMP', minTemp: '0.0', maxTemp: '5.0', loggedToday: false, last: null },
  { id: 't2', name: 'Dustbins covered', kind: 'CHECK', minTemp: null, maxTemp: null, loggedToday: true, last: { done: true, value: null, outOfRange: false, note: null, by: 'Asha', at: '2026-12-23T04:00:00Z' } }],
  documents: [{ id: 'd1', name: 'Pest control', number: null, expiresOn: '2026-12-30', daysLeft: 7, state: 'SOON' }, { id: 'd2', name: 'Licence', number: 'L1', expiresOn: '2026-01-01', daysLeft: -300, state: 'EXPIRED' }] }

describe('CompliancePage', () => {
  beforeEach(() => { api.mockReset(); api.mockImplementation((p: string) => p === '/outlets' ? Promise.resolve([{ id: 'o1' }]) : p.startsWith('/compliance/today') ? Promise.resolve(today) : Promise.resolve({})) })
  it('shows checks, expiry warnings and the not-a-certificate note', async () => {
    render(<CompliancePage isBoss />)
    expect(await screen.findByText('Fridge temperature')).toBeInTheDocument()
    expect(screen.getByText(/Expires soon/)).toBeInTheDocument(); expect(screen.getByText(/Expired ·/)).toBeInTheDocument()
    expect(screen.getAllByText(/not certify|not an FSSAI certificate|does not certify/i).length).toBeGreaterThan(0)
  })
  it('asks for a corrective action when the temperature is out of range', async () => {
    render(<CompliancePage isBoss={false} />)
    await userEvent.type(await screen.findByLabelText(/Temperature \(°C\)/), '9')
    expect(await screen.findByLabelText(/What did you do about it/)).toBeInTheDocument()
    expect(screen.queryByText('Add a check')).toBeNull()
  })
  it('sends the reading with the note', async () => {
    render(<CompliancePage isBoss={false} />)
    await userEvent.type(await screen.findByLabelText(/Temperature \(°C\)/), '9')
    await userEvent.type(await screen.findByLabelText(/What did you do about it/), 'Moved food')
    await userEvent.click(screen.getByRole('button', { name: 'Save reading' }))
    expect(api).toHaveBeenCalledWith('/compliance/tasks/t1/log', expect.objectContaining({ method: 'POST' }))
  })
  it('switches to Hindi', async () => {
    render(<CompliancePage isBoss={false} />)
    await userEvent.click(await screen.findByRole('button', { name: 'हिन्दी' }))
    expect(screen.getByText('खाद्य सुरक्षा रजिस्टर')).toBeInTheDocument()
  })
  it('shows the server message when a save fails', async () => {
    api.mockImplementation((p: string, i?: RequestInit) => p === '/outlets' ? Promise.resolve([{ id: 'o1' }]) : i?.method === 'POST' ? Promise.reject(new ApiError(402, 'SUBSCRIPTION_EXPIRED', 'Subscription ended')) : Promise.resolve(today))
    render(<CompliancePage isBoss={false} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Mark done' }))
    expect(await screen.findByText('Subscription ended')).toBeInTheDocument()
  })
})
