/** Customer-facing display: the POS tab publishes, the /display tab only listens. Same browser profile, no server, works offline. */
export const DISPLAY_CHANNEL = 'galla-display-v1'
export type DisplayState = 'IDLE' | 'ORDERING' | 'PAYING' | 'THANKS'
export type DisplayLine = { name: string; qty: string; amount: string }
/** No customer name, phone, address, table or staff names ever go in here. */
export type DisplayMessage = { type: 'cart'; state: DisplayState; outletName: string; lines: DisplayLine[]; subtotal: string }

export const displayPath = (p: string) => p.replace(/\/+$/, '') === '/display'

export function publishDisplay(msg: DisplayMessage) {
  try { const c = new BroadcastChannel(DISPLAY_CHANNEL); c.postMessage(msg); c.close() } catch { /* no BroadcastChannel: the display just stays idle */ }
}

export function listenDisplay(on: (m: DisplayMessage) => void): () => void {
  try {
    const c = new BroadcastChannel(DISPLAY_CHANNEL)
    c.onmessage = (e) => { const d = e.data as DisplayMessage | null; if (d && d.type === 'cart' && Array.isArray(d.lines)) on(d) }
    return () => c.close()
  } catch { return () => {} }
}

export function openDisplayWindow() { window.open('/display', 'galla-display', 'popup,width=900,height=700') }
