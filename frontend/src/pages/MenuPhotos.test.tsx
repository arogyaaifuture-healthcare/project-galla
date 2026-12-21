import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import MenuPage from './MenuPage'
import * as lib from '../lib/api'
import * as resize from '../lib/resizeImage'

afterEach(() => vi.restoreAllMocks())
const session = { user: { role: 'OWNER' } } as never
function mock(calls: { path: string; init?: RequestInit }[], photos: unknown[]) {
  return vi.spyOn(lib, 'api').mockImplementation((path: string, init?: RequestInit) => {
    calls.push({ path, init })
    if (path === '/outlets') return Promise.resolve([{ id: 'o1', name: 'Main' }] as never)
    if (path.startsWith('/menu/categories')) return Promise.resolve([{ id: 'c1', name: 'Mains', sortOrder: 1, active: true }] as never)
    if (path.startsWith('/menu/items?')) return Promise.resolve([{ id: 'i1', categoryId: 'c1', name: 'Thali', basePrice: '150.00', foodType: 'VEG', available: true, version: 1 }] as never)
    if (path.startsWith('/menu/photos')) return Promise.resolve(photos as never)
    if (init?.method === 'PUT' || init?.method === 'DELETE') return Promise.resolve(undefined as never)
    return Promise.resolve([] as never)
  })
}

describe('dish pictures on the menu page', () => {
  it('shrinks and uploads a chosen picture, then offers to remove it', async () => {
    const calls: { path: string; init?: RequestInit }[] = []
    mock(calls, [])
    vi.spyOn(resize, 'shrinkToJpeg').mockResolvedValue(new Blob(['x'], { type: 'image/jpeg' }))
    const { container } = render(<MenuPage session={session} />)
    await screen.findByRole('button', { name: 'Edit Thali' })
    const input = container.querySelector('input[type=file]') as HTMLInputElement
    await userEvent.upload(input, new File(['raw'], 'dal.png', { type: 'image/png' }))
    await waitFor(() => expect(calls.some((c) => c.path === '/menu/items/i1/photo' && c.init?.method === 'PUT')).toBe(true))
    const put = calls.find((c) => c.init?.method === 'PUT')!
    expect((put.init?.headers as Record<string, string>)['Content-Type']).toBe('image/jpeg')
    await userEvent.click(await screen.findByRole('button', { name: 'Remove picture of Thali' }))
    await waitFor(() => expect(calls.some((c) => c.path === '/menu/items/i1/photo' && c.init?.method === 'DELETE')).toBe(true))
    expect(screen.queryByRole('button', { name: 'Remove picture of Thali' })).not.toBeInTheDocument()
  })
  it('shows the saved picture for a dish that has one', async () => {
    mock([], [{ itemId: 'i1', version: 7 }])
    const { container } = render(<MenuPage session={session} />)
    await screen.findByRole('button', { name: 'Edit Thali' })
    await waitFor(() => expect(container.querySelector('.manager-menu-card img')?.getAttribute('src')).toContain('/api/v1/public/menu-photos/i1?v=7'))
    expect(screen.getByRole('button', { name: 'Remove picture of Thali' })).toBeInTheDocument()
  })
})
