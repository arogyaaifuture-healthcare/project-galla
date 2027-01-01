import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import ShareBillCard from './ShareBillCard'
import * as lib from '../../lib/api'
import type { Bill } from './types'

vi.mock('../../ui/Qr', () => ({ default: ({ value }: { value: string }) => <div data-testid="qr">{value}</div> }))
const bill = (over: object = {}) => ({ id: 'b1', billNumber: 'B-7', grandTotal: '331.00', status: 'PAID', customerPhone: '98765 43210', ...over }) as unknown as Bill
afterEach(() => vi.restoreAllMocks())

describe('ShareBillCard', () => {
  it('offers Send automatically only when the server and outlet have it on, and shows the status', async () => {
    const calls: string[] = []
    vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
      calls.push(`${init?.method ?? 'GET'} ${p}`)
      if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
      if (p.startsWith('/whatsapp/status')) return Promise.resolve({ available: true, autoSend: true } as never)
      if (p === '/bills/b1/whatsapp' && init?.method === 'POST') return Promise.resolve({ id: 'm1', status: 'QUEUED' } as never)
      if (p === '/bills/b1/whatsapp') return Promise.resolve([{ id: 'm1', status: 'DELIVERED', phoneMasked: '+91 98xxx xx210' }] as never)
      return Promise.reject(new Error('Unexpected request: ' + p))
    })
    render(<ShareBillCard bill={bill()} restaurant="Spice" />)
    const send = await screen.findByRole('button', { name: 'Send automatically' })
    expect(send).toBeDisabled()
    await userEvent.click(screen.getByRole('checkbox', { name: /agrees to receive this bill/ }))
    await userEvent.click(send)
    expect(await screen.findByText(/Delivered/)).toBeInTheDocument()
    expect(calls).toContain('POST /bills/b1/whatsapp')
  })
  it('hides Send automatically when the server is not connected to WhatsApp', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve((p === '/outlets' ? [{ id: 'o1' }] : { available: false, autoSend: false }) as never))
    render(<ShareBillCard bill={bill()} restaurant="Spice" />)
    await waitFor(() => expect(lib.api).toHaveBeenCalledTimes(2))
    expect(screen.queryByRole('button', { name: 'Send automatically' })).toBeNull()
  })
  it('needs the consent tick, then sends the sentence and opens WhatsApp with the link', async () => {
    const calls: string[] = []
    vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => { calls.push(`${init?.method} ${p} ${init?.body}`); return Promise.resolve({ token: 'tok123', expiresAt: 'x', phoneE164: '+919876543210', phoneMasked: 'm', consent: 'OPTED_IN' } as never) })
    const open = vi.spyOn(window, 'open').mockImplementation(() => null)
    render(<ShareBillCard bill={bill()} restaurant="Spice" />)
    const share = screen.getByRole('button', { name: 'Share on WhatsApp' })
    expect(share).toBeDisabled()
    expect(screen.getByLabelText(/mobile number/i)).toHaveValue('98765 43210')
    await userEvent.click(screen.getByRole('checkbox', { name: /agrees to receive this bill on WhatsApp from Spice/ }))
    await userEvent.click(share)
    await waitFor(() => expect(open).toHaveBeenCalled())
    expect(calls.filter((c) => c.includes('/share-link'))[0]).toContain('POST /bills/b1/share-link')
    expect(calls.filter((c) => c.includes('/share-link'))[0]).toContain('"consentConfirmed":true')
    expect(calls.filter((c) => c.includes('/share-link'))[0]).toContain('Customer agrees to receive this bill on WhatsApp from Spice.')
    const url = String(open.mock.calls[0][0])
    expect(url.startsWith('https://web.whatsapp.com/send?phone=919876543210&text=')).toBe(true)
    expect(decodeURIComponent(url)).toContain('/b/tok123')
    expect(await screen.findByTestId('qr')).toHaveTextContent('/b/tok123')
  })

  it('link only: no phone and no consent sent, WhatsApp is not opened', async () => {
    const calls: string[] = []
    vi.spyOn(lib, 'api').mockImplementation((_p: string, init?: RequestInit) => { calls.push(String(init?.body)); return Promise.resolve({ token: 't9', expiresAt: 'x', phoneE164: null, phoneMasked: '', consent: null } as never) })
    const open = vi.spyOn(window, 'open').mockImplementation(() => null)
    render(<ShareBillCard bill={bill({ customerPhone: null })} restaurant="Spice" />)
    await userEvent.click(screen.getByRole('button', { name: 'Get link or QR only' }))
    expect(await screen.findByTestId('qr')).toBeInTheDocument()
    expect(calls.filter((c) => c !== 'undefined')[0]).toBe('{"consentConfirmed":false,"allowLandline":false}')
    expect(open).not.toHaveBeenCalled()
  })

  it('shows the server message and lets the cashier confirm a landline', async () => {
    let shareCalls = 0
    const spy = vi.spyOn(lib, 'api').mockImplementation((p: string) => {
      if (!p.includes('/share-link')) return Promise.reject(new Error('not offered here'))
      shareCalls += 1
      return shareCalls === 1 ? Promise.reject(new lib.ApiError(422, 'NOT_A_MOBILE_NUMBER', 'This looks like a landline'))
        : Promise.resolve({ token: 'tk', expiresAt: 'x', phoneE164: '+912223456789', phoneMasked: 'm', consent: 'OPTED_IN' } as never)
    })
    vi.spyOn(window, 'open').mockImplementation(() => null)
    render(<ShareBillCard bill={bill()} restaurant="Spice" />)
    await userEvent.click(screen.getByRole('checkbox'))
    await userEvent.click(screen.getByRole('button', { name: 'Share on WhatsApp' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('looks like a landline')
    await userEvent.click(screen.getByRole('button', { name: /it is a mobile/ }))
    await waitFor(() => expect(shareCalls).toBe(2))
    const shared = spy.mock.calls.filter((c) => String(c[0]).includes('/share-link'))
    expect(String((shared[1][1] as RequestInit).body)).toContain('"allowLandline":true')
  })

  it('is hidden for a void bill', () => {
    const { container } = render(<ShareBillCard bill={bill({ status: 'VOID' })} restaurant="Spice" />)
    expect(container).toBeEmptyDOMElement()
  })
})
