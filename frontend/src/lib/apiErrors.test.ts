import { afterEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError } from './api'

afterEach(() => vi.restoreAllMocks())

const reply = (body: string, status: number) => vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(body, { status }))
const fail = async (p: Promise<unknown>) => { try { await p } catch (e) { return e as ApiError } throw new Error('did not fail') }

describe('errors with no readable message', () => {
  it('names the number when the server answers with an empty error', async () => {
    reply('', 502)
    const e = await fail(api('/menu/photo-import', { method: 'POST', body: '{}' }))
    expect(e.status).toBe(502)
    expect(e.message).toContain('error 502')
  })
  it('says a file is too big on 413', async () => {
    reply('', 413)
    expect((await fail(api('/x', { method: 'POST', body: '{}' }))).message).toContain('too big')
  })
  it('keeps the server message when there is one', async () => {
    reply(JSON.stringify({ code: 'AI_LIMIT', message: 'Limit reached.' }), 429)
    expect((await fail(api('/x', { method: 'POST', body: '{}' }))).message).toBe('Limit reached.')
  })
})
