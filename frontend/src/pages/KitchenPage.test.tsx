import { act, fireEvent, render, screen, within } from '@testing-library/react'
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
      if (p.startsWith('/kitchen/board/live')) return Promise.resolve({} as never)   // live link not offered here: plain refresh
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
    fireEvent.click(screen.getByRole('button', { name: /View Items/ }))
    fireEvent.click(screen.getByRole('button', { name: /Ready Dal/ }))
    fireEvent.click(await screen.findByRole('button', { name: 'Recall Dal' }))
    fireEvent.click(await screen.findByRole('button', { name: /Bump ticket/ }))
    await act(async () => { await Promise.resolve() })
    expect(calls).toEqual(['/order-items/i1/kitchen-status {"to":"READY"}', '/order-items/i1/kitchen-status {"to":"NEW"}', '/kots/k1/bump {}'])
  })

  it('shows statuses read-only for roles that cannot act', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve((p === '/outlets' ? [{ id: 'o1' }] : board([card({ level: 'DONE' })])) as never))
    render(<KitchenPage />)
    expect(await screen.findByText('New')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Start/ })).toBeNull()
    expect(screen.queryByRole('button', { name: /Bump ticket/ })).toBeNull()
  })
  it('keeps an action error visible after refreshing the board', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    let attempts = 0
    vi.spyOn(lib, 'api').mockImplementation((p: string) => {
      if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
      if (p.startsWith('/kots/')) return ++attempts === 1 ? Promise.reject(new lib.ApiError(409, 'CONFLICT', 'Ticket cannot be bumped.')) : Promise.resolve({} as never)
      return Promise.resolve(board([card()]) as never)
    })
    render(<KitchenPage canAct />)
    fireEvent.click(await screen.findByRole('button', { name: /Bump ticket/ }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Ticket cannot be bumped.')
    await act(async () => { await vi.advanceTimersByTimeAsync(5100) })
    expect(screen.getByRole('alert')).toHaveTextContent('Ticket cannot be bumped.')
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: /Bump ticket/ })) })
    expect(screen.queryByRole('alert')).toBeNull()
  })
})

describe('KitchenPage order', () => {
  it('puts the oldest unfinished ticket first and tucks finished tickets into Completed', async () => {
    const mk = (kotId: string, kotNo: number, age: number, st: string) => card({ kotId, kotNo, ageMinutes: age, level: st === 'READY' ? 'DONE' : 'NORMAL', items: [{ id: 'x' + kotNo, status: st, name: 'Dish ' + kotNo, quantity: '1', modifiers: [] }] })
    vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve((p === '/outlets' ? [{ id: 'o1' }] : board([mk('a', 1, 3, 'READY'), mk('b', 2, 5, 'NEW'), mk('c', 3, 9, 'PREPARING')])) as never))
    render(<KitchenPage />)
    await screen.findByLabelText('KOT 3')
    const order = screen.getAllByRole('article').map((a) => a.getAttribute('aria-label'))
    expect(order.slice(0, 2)).toEqual(['KOT 3', 'KOT 2'])
    expect(screen.getByText(/Completed · 1/)).toBeInTheDocument()
    expect(document.querySelector('details.kitchen-completed')).not.toHaveAttribute('open')
    expect(document.querySelector('details.kitchen-completed [aria-label="KOT 1"]')).not.toBeNull()
  })
})

const two = () => ({ serverTime: 'x', stations: [
  { id: 's1', name: 'Tandoor', warnMinutes: 10, lateMinutes: 20, cards: [card({ kotId: 'a', kotNo: 1, orderId: 'o1', orderNo: 11, items: [{ id: 'a1', status: 'READY', name: 'Naan', quantity: '2', modifiers: [] }] })] },
  { id: 's2', name: 'Curry', warnMinutes: 10, lateMinutes: 20, cards: [card({ kotId: 'b', kotNo: 2, orderId: 'o1', orderNo: 11, items: [{ id: 'b1', status: 'READY', name: 'Dal', quantity: '1', modifiers: [] }] }),
    card({ kotId: 'c', kotNo: 3, orderId: 'o2', orderNo: 12, orderType: 'TAKEAWAY', tableName: null, items: [{ id: 'c1', status: 'NEW', name: 'Rice', quantity: '3', modifiers: [] }, { id: 'c2', status: 'PREPARING', name: 'Rice', quantity: '1', modifiers: [] }] })] }] })
describe('KitchenPage S24 extras', () => {
  const mock = (calls: string[] = []) => vi.spyOn(lib, 'api').mockImplementation((p: string, o?: RequestInit) => {
    if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
    if (p.startsWith('/order-items') || p.startsWith('/kots/')) { calls.push(p + ' ' + String(o?.body ?? '')); return Promise.resolve({} as never) }
    return Promise.resolve(two() as never)
  })
  it('filters by station and by order type, and can show all stations again', async () => {
    mock(); render(<KitchenPage />)
    await screen.findByLabelText('KOT 1')
    fireEvent.click(screen.getByRole('button', { name: 'Curry' }))
    expect(screen.queryByLabelText('KOT 1')).toBeNull(); expect(screen.getByLabelText('KOT 3')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Takeaway' }))
    expect(screen.queryByLabelText('KOT 2')).toBeNull(); expect(screen.getByLabelText('KOT 3')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'All stations' })); fireEvent.click(screen.getByRole('button', { name: 'All orders' }))
    expect(screen.getByLabelText('KOT 1')).toBeInTheDocument()
  })
  it('adds up what is still to be made across tickets', async () => {
    mock(); render(<KitchenPage />)
    const box = (await screen.findByText('To make now')).closest('details')!
    expect(box).toHaveTextContent('4 × Rice')
  })
  it('shows no timer on a finished ticket', async () => {
    mock(); render(<KitchenPage />)
    expect(await screen.findByLabelText('KOT 1')).toHaveTextContent('Done')
    expect(screen.getByLabelText('KOT 1')).not.toHaveTextContent(/\d+ min/)
  })
  it('recalls a whole ticket one step', async () => {
    const calls: string[] = []; mock(calls); render(<KitchenPage canAct />)
    await screen.findByLabelText('KOT 1')
    fireEvent.click(within(screen.getByLabelText('KOT 1')).getByRole('button', { name: 'Recall ticket' }))
    await act(async () => { await Promise.resolve() })
    expect(calls).toEqual(['/order-items/a1/kitchen-status {"to":"PREPARING"}'])
  })
  it('bumps and recalls the selected ticket from the keyboard', async () => {
    const calls: string[] = []; mock(calls); render(<KitchenPage canAct />)
    await screen.findByLabelText('KOT 3')
    fireEvent.keyDown(window, { key: 'ArrowDown' })
    const first = screen.getAllByRole('article').find((a) => a.getAttribute('data-selected') === 'true')!
    expect(first).toBeTruthy()
    fireEvent.keyDown(window, { key: 'b' }); await act(async () => { await Promise.resolve() })
    expect(calls.some((c) => c.startsWith('/kots/') && c.endsWith('/bump {}'))).toBe(true)
  })
  it('shows an order from every station together in Expo and serves it when all is ready', async () => {
    const calls: string[] = []; mock(calls); render(<KitchenPage canAct />)
    await screen.findByLabelText('KOT 1')
    fireEvent.click(screen.getByRole('button', { name: 'Expo' }))
    const o = screen.getByLabelText('Order 11')
    expect(o).toHaveTextContent('All ready — pick up'); expect(o).toHaveTextContent('Naan'); expect(o).toHaveTextContent('Dal')
    expect(screen.getByLabelText('Order 12')).not.toHaveTextContent('All ready')
    fireEvent.click(within(o).getByRole('button', { name: 'Serve all' })); await act(async () => { await Promise.resolve(); await Promise.resolve() })
    expect(calls).toEqual(['/order-items/a1/kitchen-status {"to":"SERVED"}', '/order-items/b1/kitchen-status {"to":"SERVED"}'])
    expect(screen.getAllByRole('article')[0]).toHaveAccessibleName('Order 12')
  })
  it('keeps sound off until tapped, remembers the choice', async () => {
    mock(); render(<KitchenPage />)
    expect(await screen.findByRole('button', { name: /Tap to enable sound/ })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Sound on/ }))
    expect(screen.getByRole('button', { name: /Sound off/ })).toBeInTheDocument()
    expect(localStorage.getItem('galla_kds_sound')).toBe('0'); localStorage.clear()
  })

  it('shows a new ticket as soon as the live link reports a change, without waiting for the refresh', async () => {
    let liveCalls = 0; const asked: string[] = []
    vi.spyOn(lib, 'api').mockImplementation((p: string) => {
      if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
      if (p.startsWith('/kitchen/board/live')) {
        asked.push(p); liveCalls += 1
        if (liveCalls === 1) return Promise.resolve({ hash: 'h1', changed: true, board: board([card()]) } as never)
        if (liveCalls === 2) return Promise.resolve({ hash: 'h2', changed: true, board: board([card(), card({ kotId: 'k9', kotNo: 99 })]) } as never)
        return new Promise(() => undefined)   // the server is holding the request
      }
      return Promise.resolve(board([]) as never)
    })
    render(<KitchenPage />)
    expect(await screen.findByText(/KOT #99|#99/)).toBeInTheDocument()
    expect(asked[1]).toContain('since=h1')
  })

  it('carries on with the normal refresh when the live link is not available', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string) => {
      if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
      if (p.startsWith('/kitchen/board/live')) return Promise.reject(new lib.ApiError(429, 'TOO_MANY_LIVE_SCREENS', 'Too many'))
      return Promise.resolve(board([card()]) as never)
    })
    render(<KitchenPage />)
    expect((await screen.findAllByText(/Paneer Tikka/)).length).toBeGreaterThan(0)
  })
})

describe('KitchenPage new look', () => {
  const mock = () => vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve((p === '/outlets' ? [{ id: 'o1' }] : board([card(), card({ kotId: 'k2', kotNo: 8, orderNo: 13, orderType: 'TAKEAWAY', tableName: null, items: [{ id: 'i2', status: 'PREPARING', name: 'Butter Naan', quantity: '1', modifiers: [] }] })])) as never))
  it('shows the banner counts and the Kitchen Status panel', async () => {
    mock(); render(<KitchenPage />)
    await screen.findByLabelText('KOT 7')
    const tiles = within(screen.getByLabelText('Kitchen summary'))
    expect(tiles.getByText('Takeaway').nextSibling).toHaveTextContent('1')
    expect(tiles.getByText('All Orders').nextSibling).toHaveTextContent('2')
    expect(within(screen.getByLabelText('Kitchen status')).getByText('Total Orders')).toBeInTheDocument()
  })
  it('searches tickets by order number or dish and can be cleared with View All Orders', async () => {
    mock(); render(<KitchenPage />)
    await screen.findByLabelText('KOT 7')
    fireEvent.change(screen.getByLabelText('Search orders'), { target: { value: 'naan' } })
    expect(screen.queryByLabelText('KOT 7')).toBeNull(); expect(screen.getByLabelText('KOT 8')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /View All Orders/ }))
    expect(screen.getByLabelText('KOT 7')).toBeInTheDocument()
  })
  it('prints a ticket from the card footer', async () => {
    mock(); render(<KitchenPage />)
    const k = await screen.findByLabelText('KOT 7')
    expect(within(k).getByRole('button', { name: /Print ticket/ })).toBeInTheDocument()
  })
})

describe('KitchenPage ticket steps', () => {
  const one = (status: string, type = 'DINE_IN') => vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve((p === '/outlets' ? [{ id: 'o1' }] : board([card({ orderType: type, items: [{ id: 'i1', status, name: 'Dal', quantity: '1', modifiers: [] }] })])) as never))
  it.each([['NEW', 'DINE_IN', 'Accept'], ['PREPARING', 'DINE_IN', 'Mark Ready'], ['READY', 'DINE_IN', 'Mark Served'], ['READY', 'TAKEAWAY', 'Picked Up'], ['READY', 'DELIVERY', 'Out for Delivery']])('%s %s ticket shows "%s" on the big button', async (st, type, label) => {
    one(st, type); render(<KitchenPage canAct />)
    const b = await screen.findByRole('button', { name: /Bump ticket/ })
    expect(b).toHaveTextContent(label)
  })
  it('hides the per-line buttons until View Items is pressed', async () => {
    one('NEW'); render(<KitchenPage canAct />)
    await screen.findByLabelText('KOT 7')
    expect(screen.queryByRole('button', { name: /Start Dal/ })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: /View Items/ }))
    expect(screen.getByRole('button', { name: /Start Dal/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Hide Items/ })).toHaveAttribute('aria-expanded', 'true')
  })
})
