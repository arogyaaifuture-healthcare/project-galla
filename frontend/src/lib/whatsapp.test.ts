import { describe, expect, it } from 'vitest'
import { billMessage, billTokenFromPath, consentSentence, publicBillUrl, waMeUrl } from './whatsapp'

describe('whatsapp helpers', () => {
  it('wa.me keeps only digits of the phone and encodes the text', () => {
    const u = waMeUrl('+91 98765-43210', 'Hi & thanks: 100%')
    expect(u).toBe('https://wa.me/919876543210?text=Hi%20%26%20thanks%3A%20100%25')
  })
  it('without a phone it opens the chat chooser', () => { expect(waMeUrl(null, 'x')).toBe('https://wa.me/?text=x') })
  it('builds the message and link', () => {
    const link = publicBillUrl('https://galla.org.in', 'tok_1')
    expect(link).toBe('https://galla.org.in/b/tok_1')
    expect(billMessage('Spice', 'B-1', '₹331.00', link)).toContain('https://galla.org.in/b/tok_1')
    expect(consentSentence('Spice')).toBe('Customer agrees to receive this bill on WhatsApp from Spice.')
  })
  it('reads the token only from /b/<token>', () => {
    expect(billTokenFromPath('/b/abcDEF-_12')).toBe('abcDEF-_12')
    expect(billTokenFromPath('/b/abc/')).toBe('abc')
    for (const p of ['/', '/b', '/b/', '/b/a/b', '/x/b/abc', '/b/a b']) expect(billTokenFromPath(p)).toBeNull()
  })
})
