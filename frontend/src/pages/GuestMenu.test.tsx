import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import GuestMenu from './GuestMenu'
import GuestOrdersBar from './pos/GuestOrdersBar'
import { tableTokenFromPath } from '../lib/whatsapp'
import * as lib from '../lib/api'

afterEach(() => vi.restoreAllMocks())
const TOKEN = 'abcdefghijklmnopqrstuvwx'
const menu = { restaurant: 'Spice Hut', outlet: 'Main', table: 'T1', mode: 'APPROVE', categories: [{ id: 'c1', name: 'Mains' }],
  items: [{ id: 'i1', categoryId: 'c1', name: 'Thali', price: '200.00', variants: [], groupIds: [] }], groups: [] }

describe('guest QR menu', () => {
  it('reads the table code from /t/<code> only', () => {
    expect(tableTokenFromPath('/t/' + TOKEN)).toBe(TOKEN)
    expect(tableTokenFromPath('/t/short')).toBeNull()
    expect(tableTokenFromPath('/b/' + TOKEN)).toBeNull()
  })
  it('shows the menu, builds a basket and sends the order', async () => {
    const sent: { path: string; init?: RequestInit }[] = []
    vi.spyOn(lib, 'api').mockImplementation((path: string, init?: RequestInit) => {
      sent.push({ path, init })
      if (init?.method === 'POST') return Promise.resolve({ id: 'g1', status: 'PENDING', message: 'Sent to the staff' } as never)
      return Promise.resolve(menu as never)
    })
    render(<GuestMenu token={TOKEN} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Add Thali' }))
    await userEvent.click(screen.getByRole('button', { name: 'More Thali' }))
    await userEvent.click(screen.getByRole('button', { name: 'Send order' }))
    expect(await screen.findByText('Sent to the staff')).toBeTruthy()
    const post = sent.find((s) => s.init?.method === 'POST')!
    expect(post.path).toBe('/public/table/' + TOKEN + '/orders')
    expect(JSON.parse(String(post.init!.body)).lines[0]).toMatchObject({ menuItemId: 'i1', quantity: '2' })
  })
  it('says so plainly when ordering is off or the code is wrong', async () => {
    vi.spyOn(lib, 'api').mockRejectedValue(new lib.ApiError(409, 'QR_ORDERING_OFF', 'Ordering from the table is not on right now. Please ask the staff.'))
    render(<GuestMenu token={TOKEN} />)
    expect(await screen.findByText(/Please ask the staff/)).toBeTruthy()
  })
})

describe('staff guest-orders bar', () => {
  it('lists waiting orders and accepts one', async () => {
    const sent: string[] = []
    vi.spyOn(lib, 'api').mockImplementation((path: string, init?: RequestInit) => {
      sent.push((init?.method ?? 'GET') + ' ' + path)
      if (init?.method === 'POST') return Promise.resolve({} as never)
      return Promise.resolve([{ id: 'g1', tableName: 'T1', guestName: 'Asha', createdAt: new Date().toISOString(), lines: [{ name: 'Thali', quantity: '2' }] }] as never)
    })
    const changed = vi.fn()
    render(<GuestOrdersBar outletId="o1" onChanged={changed} />)
    await screen.findByText(/Table T1/)
    await userEvent.click(screen.getByRole('button', { name: /Accept and send to kitchen/ }))
    await waitFor(() => expect(changed).toHaveBeenCalled())
    expect(sent).toContain('POST /guest-orders/g1/accept')
  })
  it('shows the dish picture and a veg mark on the card', async () => {
    const withPic = { ...menu, items: [{ ...menu.items[0], foodType: 'VEG', photo: '/api/v1/public/menu-photos/i1?v=5' }] }
    vi.spyOn(lib, 'api').mockImplementation(() => Promise.resolve(withPic as never))
    const { container } = render(<GuestMenu token={TOKEN} />)
    await screen.findByRole('button', { name: 'Add Thali' })
    expect(container.querySelector('.dish-card img')?.getAttribute('src')).toContain('/api/v1/public/menu-photos/i1?v=5')
    expect(screen.getByRole('img', { name: 'Vegetarian' })).toBeInTheDocument()
  })
  it('shows the line about the dish when there is one', async () => {
    const withText = { ...menu, items: [{ ...menu.items[0], description: 'Dal, two sabzi, rice and four rotis' }] }
    vi.spyOn(lib, 'api').mockImplementation(() => Promise.resolve(withText as never))
    render(<GuestMenu token={TOKEN} />)
    await screen.findByRole('button', { name: 'Add Thali' })
    expect(screen.getByText('Dal, two sabzi, rice and four rotis')).toBeInTheDocument()
  })
})
