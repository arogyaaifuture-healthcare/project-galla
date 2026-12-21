import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import OwnOrder from './OwnOrder'
import * as lib from '../lib/api'
import { ownOrderSlugFromPath } from '../lib/whatsapp'

beforeEach(() => localStorage.clear())
afterEach(() => vi.restoreAllMocks())
const page = (o: Partial<Record<string, unknown>> = {}) => ({ restaurant: 'Spice Hub', outlet: 'Indiranagar', open: true, closedReason: null, takeaway: true, delivery: true, minOrder: '100.00', prepMinutes: 30, message: 'Fresh daily', categories: [{ id: 'c1', name: 'Mains' }],
  items: [{ id: 'i1', categoryId: 'c1', name: 'Thali', price: '150.00', variants: [], groupIds: [] }], groups: [], ...o })
function mock(p: unknown, calls: [string, unknown][] = [], send?: () => unknown) {
  return vi.spyOn(lib, 'api').mockImplementation(async (path: string, init?: RequestInit) => {
    calls.push([path, init?.body ? JSON.parse(String(init.body)) : undefined])
    if (path === '/public/order/spice-hub') { if (p instanceof Error) throw p; return p as never }
    if (path === '/public/order/spice-hub/orders') { const r = send ? send() : { id: 'o1', status: 'PENDING', message: 'Your order was sent.', prepMinutes: 30 }; if (r instanceof Error) throw r; return r as never }
    return {} as never
  })
}
async function fill() {
  await userEvent.click(await screen.findByRole('button', { name: 'Add Thali' }))
  await userEvent.type(screen.getByLabelText('Your name'), 'Ravi')
  await userEvent.type(screen.getByLabelText('Mobile number'), '98765 43210')
}

describe('OwnOrder', () => {
  it('knows the link shape', () => {
    expect(ownOrderSlugFromPath('/order/spice-hub')).toBe('spice-hub'); expect(ownOrderSlugFromPath('/order/spice-hub/')).toBe('spice-hub')
    expect(ownOrderSlugFromPath('/order/A')).toBeNull(); expect(ownOrderSlugFromPath('/orders/spice-hub')).toBeNull(); expect(ownOrderSlugFromPath('/order/-bad-')).toBeNull()
  })
  it('places a pickup order with the typed details and a retry key, then shows it was sent', async () => {
    const calls: [string, unknown][] = []; mock(page(), calls)
    render(<OwnOrder slug="spice-hub" />)
    expect(await screen.findByText('Spice Hub')).toBeInTheDocument(); expect(screen.getByText('Fresh daily')).toBeInTheDocument()
    await fill()
    await userEvent.click(screen.getByLabelText('Pickup'))
    await userEvent.click(screen.getByRole('button', { name: 'Send order' }))
    expect(await screen.findByText('Your order was sent.')).toBeInTheDocument()
    const body = calls.find(([p]) => p.endsWith('/orders'))![1] as Record<string, unknown>
    expect(body).toMatchObject({ type: 'TAKEAWAY', name: 'Ravi', phone: '98765 43210', website: '', lines: [{ menuItemId: 'i1', quantity: '1', modifierIds: [] }] })
    expect(typeof body.key).toBe('string'); expect(body.address).toBeUndefined()
  })
  it('asks for an address for delivery and holds the button until the basket reaches the minimum', async () => {
    const calls: [string, unknown][] = []; mock(page({ minOrder: '200.00' }), calls)
    render(<OwnOrder slug="spice-hub" />)
    await fill()
    expect(screen.getByText(/minimum order is ₹200.00/)).toBeInTheDocument(); expect(screen.getByRole('button', { name: 'Send order' })).toBeDisabled()
    await userEvent.click(screen.getByRole('button', { name: 'More Thali' }))
    await userEvent.click(screen.getByLabelText('Home delivery'))
    expect(screen.getByRole('button', { name: 'Send order' })).toBeDisabled()
    await userEvent.type(screen.getByLabelText('Full delivery address'), '12 MG Road, Indiranagar, Bengaluru')
    await userEvent.click(screen.getByRole('button', { name: 'Send order' }))
    await screen.findByText('Your order was sent.')
    expect(calls.find(([p]) => p.endsWith('/orders'))![1]).toMatchObject({ type: 'DELIVERY', address: '12 MG Road, Indiranagar, Bengaluru' })
  })
  it('rejects a bad phone number before sending', async () => {
    mock(page()); render(<OwnOrder slug="spice-hub" />)
    await userEvent.click(await screen.findByRole('button', { name: 'Add Thali' })); await userEvent.type(screen.getByLabelText('Your name'), 'Ravi'); await userEvent.type(screen.getByLabelText('Mobile number'), '12345')
    expect(screen.getByText('Please enter a 10 digit mobile number.')).toBeInTheDocument(); expect(screen.getByRole('button', { name: 'Send order' })).toBeDisabled()
  })
  it('shows why ordering is closed and cannot add items', async () => {
    mock(page({ open: false, closedReason: 'We take online orders from 10:00 to 22:00.' })); render(<OwnOrder slug="spice-hub" />)
    expect(await screen.findByText('We take online orders from 10:00 to 22:00.')).toBeInTheDocument(); expect(screen.getByRole('button', { name: 'Add Thali' })).toBeDisabled()
  })
  it('says so when the link is off, and shows the restaurant message when sending fails', async () => {
    mock(new lib.ApiError(404, 'NOT_FOUND', 'Page not found')); const { unmount } = render(<OwnOrder slug="spice-hub" />)
    expect(await screen.findByText('This ordering page is not available')).toBeInTheDocument(); unmount()
    mock(page(), [], () => new lib.ApiError(409, 'CLOSED', 'The kitchen is very busy.')); render(<OwnOrder slug="spice-hub" />)
    await fill(); await userEvent.click(screen.getByRole('button', { name: 'Send order' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('The kitchen is very busy.')
  })
  it('shows kitchen progress after acceptance, resumes after a reload and stops at done', async () => {
    localStorage.setItem('galla.own.spice-hub', 'o1')
    const spy = mock(page())
    spy.mockImplementation(async (path: string) => {
      if (path === '/public/order/spice-hub') return page() as never
      if (path === '/public/order/spice-hub/orders/o1') return { id: 'o1', status: 'ACCEPTED', message: 'The kitchen is making your order.', prepMinutes: 30, stage: 'PREPARING' } as never
      return {} as never
    })
    render(<OwnOrder slug="spice-hub" />)
    expect(await screen.findByText('The kitchen is making your order.')).toBeInTheDocument()
    expect(screen.getByRole('list', { name: 'Order progress' })).toBeInTheDocument()
    expect(screen.getByText('Preparing')).toHaveAttribute('aria-current', 'step')
    expect(screen.queryByText('On the way')).not.toBeInTheDocument()
    localStorage.clear()
  })
  it('forgets a finished order instead of showing it again', async () => {
    localStorage.setItem('galla.own.spice-hub', 'o1')
    const spy = mock(page())
    spy.mockImplementation(async (path: string) => {
      if (path === '/public/order/spice-hub') return page() as never
      return { id: 'o1', status: 'ACCEPTED', message: 'Thank you.', prepMinutes: 30, stage: 'DONE' } as never
    })
    render(<OwnOrder slug="spice-hub" />)
    expect(await screen.findByRole('button', { name: 'Add Thali' })).toBeInTheDocument()
    expect(localStorage.getItem('galla.own.spice-hub')).toBeNull()
  })
})
