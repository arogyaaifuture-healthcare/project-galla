import { renderHook, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { useWaitingOnlineCount } from './Shell'

afterEach(() => vi.restoreAllMocks())

describe('useWaitingOnlineCount', () => {
  it('counts only the orders still waiting for someone', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => new Response(JSON.stringify([{ status: 'MAPPED' }, { status: 'NEEDS_MAPPING' }, { status: 'ACCEPTED' }, { status: 'CANCELLED' }]), { status: 200 }))
    const { result } = renderHook(() => useWaitingOnlineCount(true))
    await waitFor(() => expect(result.current).toBe(2))
  })
  it('stays 0 and asks nothing when switched off, and when the inbox cannot be read', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => new Response('{}', { status: 503 }))
    expect(renderHook(() => useWaitingOnlineCount(false)).result.current).toBe(0)
    expect(spy).not.toHaveBeenCalled()
    const { result } = renderHook(() => useWaitingOnlineCount(true))
    await waitFor(() => expect(spy).toHaveBeenCalled())
    expect(result.current).toBe(0)
  })
})
