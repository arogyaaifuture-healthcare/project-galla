import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import AttentionOrders, { attentionPairs } from './AttentionOrders'
import type { OrderSummary } from './types'

const o = (id: string, extra: Partial<OrderSummary> = {}): OrderSummary => ({ id, orderNo: 1, orderType: 'DINE_IN', tableId: 'tb1', tableName: 'T1', status: 'OPEN', subtotal: '0', itemCount: 1, createdAt: '2026-12-09T06:00:00Z', ...extra })
afterEach(() => { cleanup(); vi.unstubAllGlobals() })
describe('orders that need a look', () => {
  it('pairs a flagged order with the other running order on its table', () => {
    const pairs = attentionPairs([o('a', { createdAt: '2026-12-09T06:00:00Z' }), o('b', { createdAt: '2026-12-09T06:30:00Z', needsAttention: true, attentionReason: 'Two orders' }), o('c', { tableId: 'tb2' })])
    expect(pairs).toHaveLength(1); expect(pairs[0].order.id).toBe('b'); expect(pairs[0].other?.id).toBe('a')
  })
  it('shows nothing when no order is flagged', () => { render(<AttentionOrders orders={[o('a')]} onChanged={() => {}} />); expect(screen.queryByRole('region')).toBeNull() })
  it('merges the later order into the earlier one', async () => {
    const calls: { url: string; body: string }[] = []; vi.stubGlobal('fetch', vi.fn(async (url: string, init: RequestInit) => { calls.push({ url: String(url), body: String(init.body) }); return new Response('{}', { status: 200, headers: { 'Content-Type': 'application/json' } }) }))
    const changed = vi.fn(); render(<AttentionOrders orders={[o('a'), o('b', { createdAt: '2026-12-09T06:30:00Z', needsAttention: true, attentionReason: 'Two orders on one table' })]} onChanged={changed} />)
    await userEvent.click(screen.getByRole('button', { name: /Merge with/ })); await waitFor(() => expect(changed).toHaveBeenCalled())
    expect(calls[0].url).toContain('/orders/a/merge'); expect(JSON.parse(calls[0].body)).toEqual({ sourceOrderId: 'b' })
  })
})
