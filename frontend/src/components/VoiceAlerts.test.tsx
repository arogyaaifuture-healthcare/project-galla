import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import VoiceAlerts from './VoiceAlerts'
import { announcement } from '../lib/voice'

const said: string[] = []
beforeEach(() => {
  said.length = 0; localStorage.clear()
  vi.stubGlobal('SpeechSynthesisUtterance', class { text: string; lang = ''; rate = 1; constructor(t: string) { this.text = t } })
  Object.defineProperty(window, 'speechSynthesis', { configurable: true, value: { cancel: () => undefined, speak: (u: { text: string }) => said.push(u.text) } })
})
afterEach(() => { vi.unstubAllGlobals(); Reflect.deleteProperty(window, 'speechSynthesis') })

describe('announcement', () => {
  it('speaks only when a count goes up', () => {
    expect(announcement({ online: 0, ready: 0 }, { online: 1, ready: 0 })).toBe('New online order. 1 order is waiting for you.')
    expect(announcement({ online: 1, ready: 0 }, { online: 3, ready: 2 })).toBe('New online order. 3 orders are waiting for you. 2 items are ready for pickup.')
    expect(announcement({ online: 2, ready: 2 }, { online: 1, ready: 2 })).toBeNull()
  })
})
describe('VoiceAlerts', () => {
  it('is silent until switched on, then speaks new orders and remembers the choice', async () => {
    const { rerender } = render(<VoiceAlerts online={0} ready={0} />)
    rerender(<VoiceAlerts online={1} ready={0} />)
    expect(said).toEqual([])
    await userEvent.click(screen.getByRole('button', { name: /Voice off/ }))
    expect(said).toEqual(['Voice alerts are on.'])
    expect(localStorage.getItem('galla.voice')).toBe('1')
    rerender(<VoiceAlerts online={2} ready={0} />)
    expect(said[said.length - 1]).toBe('New online order. 2 orders are waiting for you.')
    await userEvent.click(screen.getByRole('button', { name: /Voice on/ }))
    expect(localStorage.getItem('galla.voice')).toBeNull()
  })
  it('hides itself when the browser cannot speak', () => {
    Reflect.deleteProperty(window, 'speechSynthesis')
    render(<VoiceAlerts online={0} ready={0} />)
    expect(screen.queryByRole('button')).toBeNull()
  })
})
