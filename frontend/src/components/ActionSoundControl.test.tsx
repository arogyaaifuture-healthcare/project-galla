import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import ActionSoundControl from './ActionSoundControl'
import * as lib from '../lib/api'
import * as sound from '../lib/actionSounds'

afterEach(() => { vi.restoreAllMocks(); vi.useRealTimers() })

describe('ActionSoundControl', () => {
  it('starts muted, alerts only for new remote orders and can be muted again', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    vi.spyOn(sound, 'enableActionSounds').mockResolvedValue()
    const play = vi.spyOn(sound, 'playActionSound').mockImplementation(() => {})
    vi.spyOn(sound, 'wasCreatedLocally').mockImplementation((id) => id === 'local')
    let orders = [{ id: 'existing' }]
    const request = vi.spyOn(lib, 'api').mockImplementation((path: string) => Promise.resolve((path === '/outlets' ? [{ id: 'o1' }] : orders) as never))
    render(<ActionSoundControl monitorOrders />)
    expect(screen.getByRole('button', { name: 'Sound off' })).toHaveAttribute('aria-pressed', 'false')
    expect(request).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Sound off' }))
    await waitFor(() => expect(request).toHaveBeenCalledWith('/orders?outletId=o1'))
    expect(screen.getByRole('button', { name: 'Sound on' })).toHaveAttribute('aria-pressed', 'true')
    play.mockClear()
    orders = [{ id: 'existing' }, { id: 'local' }]
    await act(async () => { await vi.advanceTimersByTimeAsync(15000) })
    expect(play).not.toHaveBeenCalled()
    orders = [{ id: 'existing' }, { id: 'local' }, { id: 'remote' }]
    await act(async () => { await vi.advanceTimersByTimeAsync(15000) })
    expect(play).toHaveBeenCalledTimes(1)
    expect(play).toHaveBeenCalledWith('order')
    await act(async () => { await vi.advanceTimersByTimeAsync(15000) })
    expect(play).toHaveBeenCalledTimes(1)
    fireEvent.click(screen.getByRole('button', { name: 'Sound on' }))
    expect(screen.getByRole('button', { name: 'Sound off' })).toHaveAttribute('aria-pressed', 'false')
    await act(async () => { await vi.advanceTimersByTimeAsync(15000) })
    expect(play).toHaveBeenCalledTimes(1)
  })

  it('reports an audio permission failure without enabling alerts', async () => {
    vi.spyOn(sound, 'enableActionSounds').mockRejectedValue(new Error('Sound unavailable.'))
    const request = vi.spyOn(lib, 'api')
    render(<ActionSoundControl monitorOrders />)
    fireEvent.click(screen.getByRole('button', { name: 'Sound off' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Sound unavailable.')
    expect(screen.getByRole('button', { name: 'Sound off' })).toHaveAttribute('aria-pressed', 'false')
    expect(request).not.toHaveBeenCalled()
  })

  it('does not mistake an in-flight local order for a remote order', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    vi.spyOn(sound, 'enableActionSounds').mockResolvedValue()
    const play = vi.spyOn(sound, 'playActionSound').mockImplementation(() => {})
    let pending = false
    vi.spyOn(sound, 'orderCreationPending').mockImplementation(() => pending)
    vi.spyOn(sound, 'wasCreatedLocally').mockImplementation((id) => id === 'local')
    let finish: (orders: { id: string }[]) => void = () => { throw new Error('Poll not started') }
    let calls = 0
    vi.spyOn(lib, 'api').mockImplementation((path: string) => {
      if (path === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
      calls++
      if (calls === 2) return new Promise((resolve) => { finish = resolve as (orders: { id: string }[]) => void })
      return Promise.resolve((calls === 1 ? [{ id: 'old' }] : [{ id: 'old' }, { id: 'local' }]) as never)
    })
    render(<ActionSoundControl monitorOrders />)
    fireEvent.click(screen.getByRole('button', { name: 'Sound off' }))
    await waitFor(() => expect(calls).toBe(1))
    play.mockClear()
    await act(async () => { await vi.advanceTimersByTimeAsync(15000) })
    pending = true
    await act(async () => finish([{ id: 'old' }, { id: 'local' }]))
    expect(play).not.toHaveBeenCalled()
    pending = false
    await act(async () => { await vi.advanceTimersByTimeAsync(15000) })
    expect(play).not.toHaveBeenCalled()
  })

  it('reports failed order checks and recovers on a later check', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    vi.spyOn(sound, 'enableActionSounds').mockResolvedValue()
    vi.spyOn(sound, 'playActionSound').mockImplementation(() => {})
    let offline = true
    vi.spyOn(lib, 'api').mockImplementation((path: string) => {
      if (offline) return Promise.reject(new lib.ApiError(0, 'NETWORK', 'Cannot reach the server.'))
      return Promise.resolve((path === '/outlets' ? [{ id: 'o1' }] : []) as never)
    })
    render(<ActionSoundControl monitorOrders />)
    fireEvent.click(screen.getByRole('button', { name: 'Sound off' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Order alerts unavailable')
    offline = false
    await act(async () => { await vi.advanceTimersByTimeAsync(15000) })
    expect(screen.queryByRole('alert')).toBeNull()
  })
})
