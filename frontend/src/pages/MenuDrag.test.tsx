import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import MenuPage from './MenuPage'
import * as lib from '../lib/api'

afterEach(() => vi.restoreAllMocks())

describe('dragging categories', () => {
  it('drops a category onto another and saves the new order', async () => {
    const patches: { path: string; body: unknown }[] = []
    vi.spyOn(lib, 'api').mockImplementation((path: string, init?: RequestInit) => {
      if (init?.method === 'PATCH') { const body = JSON.parse(String(init.body)); patches.push({ path, body }); return Promise.resolve({ id: path.split('/').pop(), name: 'x', active: true, ...body } as never) }
      if (path === '/outlets') return Promise.resolve([{ id: 'o1', name: 'Main' }] as never)
      if (path.startsWith('/menu/categories?')) return Promise.resolve([{ id: 'a', name: 'Alpha', sortOrder: 0, active: true }, { id: 'b', name: 'Beta', sortOrder: 1, active: true }, { id: 'c', name: 'Gamma', sortOrder: 2, active: true }] as never)
      return Promise.resolve([] as never)
    })
    render(<MenuPage session={{ user: { role: 'OWNER' } } as never} />)
    const gamma = (await screen.findByRole('button', { name: /^Gamma/ })).closest('.manager-category-row') as HTMLElement
    const alpha = screen.getByRole('button', { name: /^Alpha/ }).closest('.manager-category-row') as HTMLElement
    const dt = { setData: vi.fn(), effectAllowed: '' }
    fireEvent.dragStart(gamma, { dataTransfer: dt })
    fireEvent.dragOver(alpha, { dataTransfer: dt })
    fireEvent.drop(alpha, { dataTransfer: dt })
    await waitFor(() => expect(patches.length).toBe(3))
    const order = Object.fromEntries(patches.map((p) => [p.path.split('/').pop(), (p.body as { sortOrder: number }).sortOrder]))
    expect(order).toEqual({ c: 0, a: 1, b: 2 })
  })
})
