import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import ActivityPage from './ActivityPage'
import * as lib from '../lib/api'

afterEach(() => vi.restoreAllMocks())
const events = Array.from({ length: 23 }, (_, index) => ({
  id: index + 1, at: '2026-12-05T10:00:00Z', actor: index === 22 ? '' : 'Asha',
  actorType: index === 22 ? 'SYSTEM' : 'TENANT_USER',
  action: index === 22 ? 'BILL_CREATED' : 'MENU_ITEM_CREATED',
  entityType: index === 22 ? 'bill' : 'menu_item',
}))

describe('ActivityPage', () => {
  it('paginates the recent audit feed and filters by action, actor and area', async () => {
    const request = vi.spyOn(lib, 'api').mockResolvedValue(events as never)
    render(<ActivityPage />)
    expect(await screen.findByText('Recent activity')).toBeInTheDocument()
    expect(request).toHaveBeenCalledWith('/audit?limit=100')
    expect(screen.getAllByText('Menu item created')).toHaveLength(10)
    expect(within(screen.getByRole('navigation', { name: 'Activity pagination' })).getByText('Showing 1–10 of 23')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Page 3' }))
    expect(screen.getByText('System')).toBeInTheDocument()
    await userEvent.selectOptions(screen.getByLabelText('Area'), 'menu_item')
    expect(screen.queryByText('System')).toBeNull()
    expect(within(screen.getByRole('navigation', { name: 'Activity pagination' })).getByText('Showing 1–10 of 22')).toBeInTheDocument()
    await userEvent.clear(screen.getByLabelText('Search activity'))
    await userEvent.type(screen.getByLabelText('Search activity'), 'missing')
    expect(screen.getByText('No matching activity')).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Activity pagination' })).toBeNull()
  })

  it('shows a load failure and retries without showing an empty audit log', async () => {
    vi.spyOn(lib, 'api').mockRejectedValueOnce(new lib.ApiError(403, 'FORBIDDEN', 'Not allowed.')).mockResolvedValueOnce([] as never)
    render(<ActivityPage />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Not allowed.')
    expect(screen.queryByText('Nothing has happened yet.')).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Retry' }))
    expect(await screen.findByText('Nothing has happened yet.')).toBeInTheDocument()
  })
})
