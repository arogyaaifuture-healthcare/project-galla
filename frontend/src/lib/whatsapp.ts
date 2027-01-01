/** Helpers for sharing a bill on WhatsApp. The phone must already be in international form ("+919876543210"): the server checks and returns it. */

/** The exact sentence the cashier confirms with the customer. It is stored with the consent, word for word. */
export const consentSentence = (restaurant: string) => `Customer agrees to receive this bill on WhatsApp from ${restaurant}.`

/** "08/12/2026 22:18", the same day-first form the restaurant's bill shows. */
export function billDate(iso: string): string {
  const d = new Date(iso); if (Number.isNaN(d.getTime())) return ''
  const p = (n: number) => String(n).padStart(2, '0')
  return `${p(d.getDate())}/${p(d.getMonth() + 1)}/${d.getFullYear()} ${p(d.getHours())}:${p(d.getMinutes())}`
}

export type BillMessageInput = { restaurant: string; guestName?: string | null; amount: string; generatedAt: string; link: string }

/** The message the guest receives: greeting, thank you, amount, date, link, and a one-line feedback question. */
export function billMessage(m: BillMessageInput): string {
  const name = (m.guestName ?? '').trim()
  const when = billDate(m.generatedAt)
  return [
    `Dear ${name || 'guest'},`,
    '',
    `Thank you for your recent order at ${m.restaurant}!`,
    'Your invoice is now available. ✨',
    '',
    `💰 Amount : ${m.amount}`,
    ...(when ? [`📅 Date : ${when}`] : []),
    `🔗 View Invoice : ${m.link}`,
    '',
    `How was your experience with your order at ${m.restaurant} today? Just reply to this message and tell us.`,
  ].join('\n')
}

/** Phones and tablets use wa.me (it opens the WhatsApp app). Computers go straight to WhatsApp Web, so a cashier who is already
 *  logged in skips WhatsApp's "open app or continue to web" page. Digits only; the text is URL-encoded. Without a phone it opens the "choose a chat" screen. */
export function waMeUrl(phoneE164: string | null | undefined, text: string): string {
  const digits = (phoneE164 ?? '').replace(/\D/g, '')
  const desktop = typeof navigator !== 'undefined' && !/Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent || '')
  if (desktop && digits) return `https://web.whatsapp.com/send?phone=${digits}&text=${encodeURIComponent(text)}`
  return `https://wa.me/${digits}?text=${encodeURIComponent(text)}`
}

export const publicBillUrl = (origin: string, token: string) => `${origin}/b/${token}`

/** The token of a public bill address like "/b/abc123", or null for any other page. */
export function billTokenFromPath(pathname: string): string | null {
  const m = /^\/b\/([A-Za-z0-9_-]{1,64})\/?$/.exec(pathname)
  return m ? m[1] : null
}

/** A guest scanning the QR on a table: /t/<code>. */
export function tableTokenFromPath(pathname: string): string | null {
  const m = /^\/t\/([A-Za-z0-9_-]{16,64})\/?$/.exec(pathname)
  return m ? m[1] : null
}

/** A customer opening the restaurant's own ordering link: /order/<name>. */
export function ownOrderSlugFromPath(pathname: string): string | null {
  const m = /^\/order\/([a-z0-9][a-z0-9-]{1,38}[a-z0-9])\/?$/.exec(pathname)
  return m ? m[1] : null
}
