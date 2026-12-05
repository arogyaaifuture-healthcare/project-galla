import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import KitchenPage from './KitchenPage'
import * as lib from '../lib/api'

const card = (over: object = {}) => ({ kotId: 'k1', kotNo: 7, orderId: 'o1', orderNo: 12, orderType: 'DINE_IN', tableName: 'T4', ageMinutes: 3, level: 'NORMAL',
  items: [{ id: 'i1', status: 'NEW', name: 'Paneer Tikka (Half)', quantity: '2', notes: 'less spicy', modifiers: ['Extra cheese'] }], ...over })
const board = (cards: unknown[]) => ({ serverTime: '2026-12-04T10:00:00Z', stations: cards.length ? [{ id: 's1', name: 'Tandoor', warnMinutes: 10, lateMinutes: 20, cards }] : [] })
afterEach(() => { vi.restoreAllMocks(); vi.useRealTimers() })

describe('KitchenPage', () => {
  it('shows KOT cards by station with items, notes, modifiers and age colour', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve((p === '/outlets' ? [{ id: 'o1' }] : board([card(), card({ kotId: 'k2', kotNo: 8, level: 'LATE', ageMinutes: 25, orderType: 'TAKEAWAY', tableName: null })])) as never))
    render(<KitchenPage />)
    expect(await screen.findByLabelText('Station Tandoor')).toBeInTheDocument()
    expect(screen.getByText(/KOT #7 · Table T4/)).toBeInTheDocument()
    expect(screen.getAllByText(/Paneer Tikka \(Half\) \(Extra cheese\)/)).toHaveLength(2)
    expect(screen.getAllByText(/less spicy/)).toHaveLength(2)
    expect(screen.getByLabelText('KOT 8')).toHaveClass('late')
    expect(screen.getByText(/25 min · late/)).toBeInTheDocument()
    expect(screen.getByLabelText('KOT 7')).toHaveClass('normal')
  })

  it('says so when there is nothing to cook', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve((p === '/outlets' ? [{ id: 'o1' }] : board([])) as never))
    render(<KitchenPage />)
    expect(await screen.findByText(/Nothing to cook right now/)).toBeInTheDocument()
  })

  it('refreshes by itself and keeps the last board when a refresh fails', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    let n = 0
    vi.spyOn(lib, 'api').mockImplementation((p: string) => {
      if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
      n += 1
      return n === 1 ? Promise.resolve(board([card()]) as never) : n === 2 ? Promise.resolve(board([card(), card({ kotId: 'k3', kotNo: 9 })]) as never) : Promise.reject(new lib.ApiError(0, 'NETWORK', 'Cannot reach the server.'))
    })
    render(<KitchenPage />)
    expect(await screen.findByLabelText('KOT 7')).toBeInTheDocument()
    await act(async () => { await vi.advanceTimersByTimeAsync(5100) })
    expect(await screen.findByLabelText('KOT 9')).toBeInTheDocument()
    await act(async () => { await vi.advanceTimersByTimeAsync(5100) })
    expect(await screen.findByRole('alert')).toHaveTextContent('Cannot reach the server. Showing the last update.')
    expect(screen.getByLabelText('KOT 9')).toBeInTheDocument()
  })

  it('lets kitchen staff move a line, recall it and bump the ticket', async () => {
    const calls: string[] = []
    vi.spyOn(lib, 'api').mockImplementation((p: string, o?: RequestInit) => {
      if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
      if (p.startsWith('/order-items') || p.startsWith('/kots/')) { calls.push(p + ' ' + String(o?.body ?? '')); return Promise.resolve({} as never) }
      return Promise.resolve(board([card({ items: [{ id: 'i1', status: 'PREPARING', name: 'Dal', quantity: '1', modifiers: [] }] })]) as never)
    })
    render(<KitchenPage canAct />)
    expect(await screen.findByText('Preparing')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Ready Dal/ }))
    fireEvent.click(await screen.findByRole('button', { name: 'Recall Dal' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Bump ticket' }))
    await act(async () => { await Promise.resolve() })
    expect(calls).toEqual(['/order-items/i1/kitchen-status {"to":"READY"}', '/order-items/i1/kitchen-status {"to":"NEW"}', '/kots/k1/bump {}'])
  })

  it('shows statuses read-only for roles that cannot act', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve((p === '/outlets' ? [{ id: 'o1' }] : board([card({ level: 'DONE' })])) as never))
    render(<KitchenPage />)
    expect(await screen.findByText('New')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Start/ })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Bump ticket' })).toBeNull()
  })
})

describe('KitchenPage order', () => {
  it('puts the oldest unfinished ticket first and sinks finished tickets to the bottom', async () => {
    const mk = (kotId: string, kotNo: number, age: number, st: string) => card({ kotId, kotNo, ageMinutes: age, level: st === 'READY' ? 'DONE' : 'NORMAL', items: [{ id: 'x' + kotNo, status: st, name: 'Dish ' + kotNo, quantity: '1', modifiers: [] }] })
    vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve((p === '/outlets' ? [{ id: 'o1' }] : board([mk('a', 1, 3, 'READY'), mk('b', 2, 5, 'NEW'), mk('c', 3, 9, 'PREPARING')])) as never))
    render(<KitchenPage />)
    await screen.findByLabelText('KOT 3')
    const order = screen.getAllByRole('article').map((a) => a.getAttribute('aria-label'))
    expect(order).toEqual(['KOT 3', 'KOT 2', 'KOT 1'])
    expect(screen.getByRole('separator')).toHaveTextContent('Ready · completed')
  })
})
