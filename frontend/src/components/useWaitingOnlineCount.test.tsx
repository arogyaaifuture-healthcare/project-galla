import { renderHook, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { useWaitingOnlineCount } from './Shell'

afterEach(() => vi.restoreAllMocks())

describe('useWaitingOnlineCount', () => {
  it('counts only the orders still waiting for someone, and adds the ones waiting from the own link', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const p = String(u)
      const body = p.includes('/own-orders') ? [{ id: 'a' }, { id: 'b' }, { id: 'c' }] : p.endsWith('/outlets') ? [{ id: 'o1' }] : [{ status: 'MAPPED' }, { status: 'NEEDS_MAPPING' }, { status: 'ACCEPTED' }, { status: 'CANCELLED' }]
      return new Response(JSON.stringify(body), { status: 200 })
    })
    const { result } = renderHook(() => useWaitingOnlineCount(true))
    await waitFor(() => expect(result.current).toBe(5))
  })
  it('still shows the platform count when the own-link list cannot be read', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => String(u).includes('/integrations/') ? new Response(JSON.stringify([{ status: 'MAPPED' }]), { status: 200 }) : new Response('{}', { status: 500 }))
    const { result } = renderHook(() => useWaitingOnlineCount(true))
    await waitFor(() => expect(result.current).toBe(1))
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
