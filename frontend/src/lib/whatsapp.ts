/** Helpers for sharing a bill on WhatsApp. The phone must already be in international form ("+919876543210"): the server checks and returns it. */

/** The exact sentence the cashier confirms with the customer. It is stored with the consent, word for word. */
export const consentSentence = (restaurant: string) => `Customer agrees to receive this bill on WhatsApp from ${restaurant}.`

export const billMessage = (restaurant: string, billNumber: string, total: string, link: string) =>
  `Thank you for visiting ${restaurant}! Your bill ${billNumber} (${total}) is here: ${link}`

/** wa.me wants digits only; the text is URL-encoded. Without a phone it opens WhatsApp's own "choose a chat" screen. */
export function waMeUrl(phoneE164: string | null | undefined, text: string): string {
  const digits = (phoneE164 ?? '').replace(/\D/g, '')
  return `https://wa.me/${digits}?text=${encodeURIComponent(text)}`
}

export const publicBillUrl = (origin: string, token: string) => `${origin}/b/${token}`

/** The token of a public bill address like "/b/abc123", or null for any other page. */
export function billTokenFromPath(pathname: string): string | null {
  const m = /^\/b\/([A-Za-z0-9_-]{1,64})\/?$/.exec(pathname)
  return m ? m[1] : null
}
