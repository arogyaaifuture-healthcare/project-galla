import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import MenuPage from './MenuPage'
import * as lib from '../lib/api'

afterEach(() => vi.restoreAllMocks())
const session = { user: { role: 'OWNER' } } as never

function mock(calls: { path: string; init?: RequestInit }[]) {
  return vi.spyOn(lib, 'api').mockImplementation((path: string, init?: RequestInit) => {
    calls.push({ path, init })
    if (path === '/outlets') return Promise.resolve([{ id: 'o1', name: 'Main' }] as never)
    if (path.startsWith('/menu/categories?')) return Promise.resolve([
      { id: 'c1', name: 'Mains', sortOrder: 1, active: true }, { id: 'c2', name: 'Empty', sortOrder: 2, active: true }, { id: 'c3', name: 'Gone', sortOrder: 3, active: false }] as never)
    if (path.startsWith('/menu/items?')) return Promise.resolve([{ id: 'i1', categoryId: 'c1', name: 'Thali', basePrice: '150.00', foodType: 'VEG', available: true, version: 1 }] as never)
    if (init?.method === 'PATCH' && path.startsWith('/menu/items/')) return Promise.resolve({ id: 'i1', categoryId: 'c1', name: 'Thali', basePrice: '150.00', foodType: 'VEG', available: true, active: false, version: 2 } as never)
    return Promise.resolve([] as never)
  })
}

describe('removing from the menu', () => {
  it('asks first, then hides the dish', async () => {
    const calls: { path: string; init?: RequestInit }[] = []; mock(calls)
    const ask = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    render(<MenuPage session={session} />)
    const btn = await screen.findByRole('button', { name: 'Remove Thali' })
    await userEvent.click(btn)
    expect(calls.some((c) => c.init?.method === 'PATCH')).toBe(false)
    await userEvent.click(btn)
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Remove Thali' })).not.toBeInTheDocument())
    const patch = calls.find((c) => c.init?.method === 'PATCH')!
    expect(patch.path).toBe('/menu/items/i1'); expect(JSON.parse(String(patch.init?.body))).toEqual({ active: false, version: 1 })
    expect(ask).toHaveBeenCalledTimes(2)
  })
  it('lets only an empty category be removed and does not list removed ones', async () => {
    const calls: { path: string; init?: RequestInit }[] = []; mock(calls)
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    render(<MenuPage session={session} />)
    await screen.findByRole('button', { name: 'Remove Thali' })
    expect(screen.queryByText('Gone')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Remove category Mains' })).toBeDisabled()
    await userEvent.click(screen.getByRole('button', { name: 'Remove category Empty' }))
    await waitFor(() => expect(calls.some((c) => c.path === '/menu/categories/c2' && c.init?.method === 'PATCH')).toBe(true))
  })
})
