import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import BillFeedback from './BillFeedback'

const api = vi.fn()
vi.mock('../lib/api', async (orig) => ({ ...(await orig<typeof import('../lib/api')>()), api: (...a: unknown[]) => api(...a) }))

describe('BillFeedback', () => {
  beforeEach(() => api.mockReset())
  it('asks for stars, sends them and shows the Google button for a happy answer', async () => {
    api.mockImplementation((_p: string, init?: RequestInit) => init?.method === 'POST' ? Promise.resolve({ given: true, rating: 5, reviewUrl: 'https://g.page/r/x/review' }) : Promise.resolve({ given: false, rating: null, reviewUrl: null }))
    render(<BillFeedback token="abc" />)
    await userEvent.click(await screen.findByRole('radio', { name: '5 stars' }))
    await userEvent.click(screen.getByRole('button', { name: 'Send feedback' }))
    expect(await screen.findByRole('link', { name: 'Share it on Google' })).toHaveAttribute('href', 'https://g.page/r/x/review')
    expect(JSON.parse((api.mock.calls[1][1] as RequestInit).body as string)).toEqual({ rating: 5 })
  })
  it('keeps a low answer private and shows no Google button', async () => {
    api.mockImplementation((_p: string, init?: RequestInit) => init?.method === 'POST' ? Promise.resolve({ given: true, rating: 2, reviewUrl: null }) : Promise.resolve({ given: false, rating: null, reviewUrl: null }))
    render(<BillFeedback token="abc" />)
    await userEvent.click(await screen.findByRole('radio', { name: '2 stars' }))
    await userEvent.type(screen.getByLabelText(/Anything to add/), 'Cold')
    await userEvent.click(screen.getByRole('button', { name: 'Send feedback' }))
    expect(await screen.findByText(/went to the restaurant owner/)).toBeInTheDocument()
    expect(screen.queryByRole('link')).toBeNull()
  })
  it('shows only a thank-you when already answered, and nothing when the page cannot load', async () => {
    api.mockResolvedValueOnce({ given: true, rating: 4, reviewUrl: null })
    const { unmount } = render(<BillFeedback token="abc" />)
    expect(await screen.findByText(/Thank you for your feedback/)).toBeInTheDocument(); unmount()
    api.mockRejectedValueOnce(new Error('x'))
    const { container } = render(<BillFeedback token="abc" />)
    await Promise.resolve(); expect(container).toBeEmptyDOMElement()
  })
})
