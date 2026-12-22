import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import OutletSwitcher from './OutletSwitcher'
import { ApiError } from '../lib/api'

const api = vi.fn()
vi.mock('../lib/api', async (orig) => ({ ...(await orig<typeof import('../lib/api')>()), api: (...a: unknown[]) => api(...a) }))

describe('OutletSwitcher', () => {
  beforeEach(() => { localStorage.clear(); api.mockReset() })
  it('is plain text for a manager with one outlet', async () => {
    api.mockResolvedValue([{ id: 'a', name: 'Main' }])
    render(<OutletSwitcher name="Main" role="MANAGER" />)
    await waitFor(() => expect(api).toHaveBeenCalled())
    expect(screen.queryByRole('button')).toBeNull()
  })
  it('lets the owner add an outlet and shows the plan limit message', async () => {
    api.mockImplementation((_path: string, init?: RequestInit) => init?.method === 'POST' ? Promise.reject(new ApiError(409, 'PLAN_LIMIT_OUTLETS', 'Your plan allows 1 outlet (you have 1).')) : Promise.resolve([{ id: 'a', name: 'Main' }]))
    render(<OutletSwitcher name="Main" role="OWNER" />)
    await userEvent.click(screen.getByRole('button', { name: /Main/ }))
    await userEvent.click(screen.getByRole('button', { name: '+ Add outlet' }))
    await userEvent.type(screen.getByLabelText('Outlet name'), 'Second')
    await userEvent.click(screen.getByRole('button', { name: 'Add outlet' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Your plan allows 1 outlet')
  })
  it('lists the outlets when there are several', async () => {
    api.mockResolvedValue([{ id: 'a', name: 'Main' }, { id: 'b', name: 'Second' }])
    render(<OutletSwitcher name="Main" role="CASHIER" />)
    await userEvent.click(await screen.findByRole('button', { name: /Main/ }))
    expect(screen.getByRole('menuitem', { name: 'Second' })).toBeInTheDocument()
  })
})
