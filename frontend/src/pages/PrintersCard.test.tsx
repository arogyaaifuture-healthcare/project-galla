import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PrintersCard from './PrintersCard'
import { sendToPrinter } from '../lib/printing'

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
afterEach(() => vi.restoreAllMocks())

describe('PrintersCard', () => {
  it('lists printers, adds a browser printer and runs a test print', async () => {
    const calls: { url: string; method: string; body?: string }[] = []
    let list = [{ id: 'p1', name: 'Front desk', purpose: 'BILL', paperWidthMm: 58, connection: 'BROWSER', active: true }]
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u); const method = init?.method ?? 'GET'; calls.push({ url, method, body: init?.body as string | undefined })
      if (url.endsWith('/outlets')) return json([{ id: 'o1' }])
      if (url.includes('/print-agents') || url.includes('/print-jobs')) return json([])
      if (method === 'POST' && url.endsWith('/test')) return json({ mode: 'JOB', jobId: 'j1' })
      if (method === 'POST') { list = [...list, { id: 'p2', name: 'Kitchen', purpose: 'KOT', paperWidthMm: 80, connection: 'BROWSER', active: true }]; return json(list[1], 201) }
      return json(list)
    })
    render(<PrintersCard />)
    expect(await screen.findByText('Front desk')).toBeInTheDocument(); expect(screen.getByRole('cell', { name: '58 mm' })).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Name'), 'Kitchen'); await userEvent.selectOptions(screen.getByLabelText('Used for'), 'KOT')
    await userEvent.click(screen.getByRole('button', { name: 'Add printer' }))
    expect(await screen.findByText('Printer added.')).toBeInTheDocument()
    expect(JSON.parse(calls.find((c) => c.method === 'POST')!.body!)).toMatchObject({ outletId: 'o1', name: 'Kitchen', purpose: 'KOT', paperWidthMm: '80', connection: 'BROWSER' })
    expect(await screen.findByRole('cell', { name: 'Kitchen tickets' })).toBeInTheDocument()
    await userEvent.click(screen.getAllByRole('button', { name: 'Test print' })[0])
    await waitFor(() => expect(screen.getByText('Test page sent to the printer.')).toBeInTheDocument())
  })
  it('shows the server message when adding fails', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => String(u).endsWith('/outlets') ? json([{ id: 'o1' }]) : init?.method === 'POST' ? json({ title: 'x', status: 422, code: 'VALIDATION', detail: 'Bad', errors: [{ field: 'name', message: 'Name is required' }] }, 422) : json([]))
    render(<PrintersCard />)
    await userEvent.type(await screen.findByLabelText('Name'), 'A'); await userEvent.click(screen.getByRole('button', { name: 'Add printer' }))
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.getByLabelText('Name')).toHaveValue('A')
  })
})
describe('sendToPrinter', () => {
  it('prints the returned page in a hidden frame and reports queued jobs', async () => {
    const f = vi.spyOn(globalThis, 'fetch')
    f.mockImplementationOnce(async () => json({ mode: 'HTML', html: '<p>x</p>' })); expect(await sendToPrinter('bills', 'b1')).toBe('Opened the print dialog.')
    expect(document.querySelector('iframe')).not.toBeNull()
    f.mockImplementationOnce(async () => json({ mode: 'JOB', jobId: 'j' })); expect(await sendToPrinter('kots', 'k1', { duplicate: true })).toBe('Sent to the printer.')
  })
})

describe('print agents', () => {
  it('creates an agent and shows its token once, then adds an agent printer', async () => {
    const posts: { url: string; body: string }[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u)
      if (url.endsWith('/outlets')) return json([{ id: 'o1' }])
      if (init?.method === 'POST') { posts.push({ url, body: String(init.body) }); return url.endsWith('/print-agents') ? json({ id: 'a1', name: 'PC', token: 'galla_agt_secret' }, 201) : json({ id: 'p9' }, 201) }
      if (url.includes('/print-agents')) return json([{ id: 'a1', name: 'PC', active: true, online: true }])
      if (url.includes('/print-jobs')) return json([{ id: 'j1', printer: 'Thermal', docType: 'BILL', status: 'FAILED', attempts: 5, lastError: 'Printer offline', createdAt: '2026-12-04T10:00:00Z' }])
      return json([])
    })
    render(<PrintersCard />)
    await userEvent.type(await screen.findByLabelText('Agent name'), 'PC'); await userEvent.click(screen.getByRole('button', { name: 'Add print agent' }))
    expect(await screen.findByText('galla_agt_secret')).toBeInTheDocument()
    expect(await screen.findByText(/Printer offline/)).toBeInTheDocument(); expect(screen.getByText('Online')).toBeInTheDocument()
    await userEvent.selectOptions(screen.getByLabelText('Connection'), 'AGENT')
    await userEvent.type(screen.getByLabelText('Name'), 'Thermal'); await userEvent.selectOptions(screen.getByLabelText('Print agent'), 'a1'); await userEvent.type(screen.getByLabelText('Printer address'), 'tcp://192.168.1.50:9100')
    await userEvent.click(screen.getByRole('button', { name: 'Add printer' }))
    await waitFor(() => expect(posts.some((p) => p.url.endsWith('/printers') && JSON.parse(p.body).agentId === 'a1' && JSON.parse(p.body).deviceAddress === 'tcp://192.168.1.50:9100')).toBe(true))
    await userEvent.click(screen.getByRole('button', { name: 'Retry' }))
    await waitFor(() => expect(posts.some((p) => p.url.endsWith('/print-jobs/j1/retry'))).toBe(true))
  })
})
