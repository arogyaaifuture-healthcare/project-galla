import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import FeedbackPage from './FeedbackPage'

const api = vi.fn()
vi.mock('../../lib/api', async (orig) => ({ ...(await orig<typeof import('../../lib/api')>()), api: (...a: unknown[]) => api(...a) }))
const report = { count: 2, average: '3.5', stars: [0, 1, 0, 0, 1], recent: [{ id: 'f1', billNumber: 'B-1', rating: 2, comment: 'Cold food', createdAt: '2026-12-20T10:00:00Z' }], reviewUrl: null }

describe('FeedbackPage', () => {
  beforeEach(() => { api.mockReset(); api.mockImplementation((p: string, init?: RequestInit) => p === '/outlets' ? Promise.resolve([{ id: 'o1' }]) : init?.method === 'PUT' ? Promise.resolve({ url: 'x' }) : Promise.resolve(report)) })
  it('shows the average, the stars and the comment', async () => {
    render(<FeedbackPage isOwner />)
    expect(await screen.findByText('3.5')).toBeInTheDocument(); expect(screen.getByText('Cold food')).toBeInTheDocument()
  })
  it('saves the review link for the owner and hides the form from a manager', async () => {
    const { unmount } = render(<FeedbackPage isOwner />)
    await userEvent.type(await screen.findByLabelText(/Google review link/), 'https://g.page/r/abc/review')
    await userEvent.click(screen.getByRole('button', { name: 'Save link' }))
    expect(await screen.findByText(/Saved/)).toBeInTheDocument()
    expect(api).toHaveBeenCalledWith('/feedback/review-link?outletId=o1', expect.objectContaining({ method: 'PUT' })); unmount()
    render(<FeedbackPage isOwner={false} />)
    await screen.findByText('3.5'); expect(screen.queryByLabelText(/Google review link/)).toBeNull()
  })
})
