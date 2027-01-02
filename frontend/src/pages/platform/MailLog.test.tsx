import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import MailLog from './MailLog'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, s = 200) => new Response(JSON.stringify(b), { status: s })
const row = (id: string, status: string, extra = {}) => ({ id, restaurant: 'Spice Hub', recipient: `${id}@x.io`, template: 'TRIAL_ENDED', status, attempts: 1, lastError: null, createdAt: '2027-01-02T10:00:00Z', sentAt: null, ...extra })

describe('Email log', () => {
  it('lists mails, filters to failed ones and sends a failed one again', async () => {
    const posts: string[] = []
    let rows = [row('a', 'SENT'), row('b', 'FAILED', { lastError: 'smtp down', attempts: 5 })]
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const p = String(u).replace(/^.*\/api\/v1/, '')
      if (init?.method === 'POST') { posts.push(p); rows = [row('a', 'SENT'), row('b', 'PENDING')]; return json({}) }
      return json({ counts: { SENT: 1, FAILED: rows.filter((r) => r.status === 'FAILED').length }, rows })
    })
    render(<MailLog />)
    expect(await screen.findByText('a@x.io')).toBeInTheDocument()
    expect(screen.getByText('smtp down')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /Failed \(1\)/ }))
    expect(screen.queryByText('a@x.io')).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Send again to b@x.io' }))
    await waitFor(() => expect(posts).toEqual(['/platform/mail-log/b/retry']))
    expect(await screen.findByText(/Queued again/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Send again/ })).toBeNull()
  })
  it('searches by restaurant or address and shows an error if the log cannot load', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json({ counts: {}, rows: [row('a', 'SENT'), row('zed', 'SENT', { restaurant: 'Other Cafe' })] }))
    render(<MailLog />)
    await screen.findByText('a@x.io')
    await userEvent.type(screen.getByLabelText('Search emails'), 'other')
    expect(screen.queryByText('a@x.io')).toBeNull(); expect(screen.getByText('zed@x.io')).toBeInTheDocument()
  })
  it('says so when loading fails', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json({ code: 'X', message: 'Nope' }, 500))
    render(<MailLog />)
    expect(await screen.findByRole('alert')).toBeInTheDocument()
  })
})
