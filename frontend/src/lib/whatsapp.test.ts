import { describe, expect, it } from 'vitest'
import { billMessage, billTokenFromPath, consentSentence, publicBillUrl, waMeUrl } from './whatsapp'

describe('whatsapp helpers', () => {
  const ua = (v: string) => Object.defineProperty(navigator, 'userAgent', { value: v, configurable: true })
  it('on a computer it opens WhatsApp Web directly, so the "open app or continue" page is skipped', () => {
    ua('Mozilla/5.0 (Macintosh; Intel Mac OS X) Chrome/120')
    expect(waMeUrl('+91 98765-43210', 'Hi & thanks')).toBe('https://web.whatsapp.com/send?phone=919876543210&text=Hi%20%26%20thanks')
  })
  it('wa.me keeps only digits of the phone and encodes the text (phones and tablets)', () => {
    ua('Mozilla/5.0 (Linux; Android 14; Pixel) Mobile Safari/537.36')
    const u = waMeUrl('+91 98765-43210', 'Hi & thanks: 100%')
    expect(u).toBe('https://wa.me/919876543210?text=Hi%20%26%20thanks%3A%20100%25')
  })
  it('without a phone it opens the chat chooser', () => { ua('Mozilla/5.0 (iPhone) Mobile'); expect(waMeUrl(null, 'x')).toBe('https://wa.me/?text=x') })
  it('builds the message and link', () => {
    const link = publicBillUrl('https://galla.org.in', 'tok_1')
    expect(link).toBe('https://galla.org.in/b/tok_1')
    const m = billMessage({ restaurant: 'Spice', guestName: ' Jatin ', amount: '₹331.00', generatedAt: '2026-12-08T16:48:00', link })
    expect(m).toContain('Dear Jatin,')
    expect(m).toContain('Thank you for your recent order at Spice!')
    expect(m).toContain('💰 Amount : ₹331.00')
    expect(m).toContain('📅 Date : 08/12/2026 16:48')
    expect(m).toContain('🔗 View Invoice : https://galla.org.in/b/tok_1')
    expect(m).toContain('How was your experience with your order at Spice today?')
    expect(billMessage({ restaurant: 'Spice', amount: '₹1.00', generatedAt: 'bad', link })).toMatch(/^Dear guest,/)
    expect(billMessage({ restaurant: 'Spice', amount: '₹1.00', generatedAt: 'bad', link })).not.toContain('Date')
    expect(consentSentence('Spice')).toBe('Customer agrees to receive this bill on WhatsApp from Spice.')
  })
  it('reads the token only from /b/<token>', () => {
    expect(billTokenFromPath('/b/abcDEF-_12')).toBe('abcDEF-_12')
    expect(billTokenFromPath('/b/abc/')).toBe('abc')
    for (const p of ['/', '/b', '/b/', '/b/a/b', '/x/b/abc', '/b/a b']) expect(billTokenFromPath(p)).toBeNull()
  })
})
