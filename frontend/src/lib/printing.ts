import { api } from './api'

export type PrintResult = { mode: 'HTML' | 'JOB'; jobId?: string | null; html?: string | null }

/** Prints a standalone page through a hidden iframe so the app screen is untouched. Browsers show their print dialog unless kiosk printing is on. */
export function printHtml(html: string): void {
  const frame = document.createElement('iframe')
  frame.setAttribute('aria-hidden', 'true'); frame.style.cssText = 'position:fixed;right:0;bottom:0;width:0;height:0;border:0'
  frame.onload = () => { try { frame.contentWindow?.focus(); frame.contentWindow?.print() } finally { setTimeout(() => frame.remove(), 60_000) } }
  frame.srcdoc = html
  document.body.appendChild(frame)
}

/** Asks the server to print a bill or kitchen ticket and says what happened, in words for the person at the counter. */
export async function sendToPrinter(kind: 'bills' | 'kots', id: string, opts: { printerId?: string; duplicate?: boolean } = {}): Promise<string> {
  const r = await api<PrintResult>(`/${kind}/${id}/print`, { method: 'POST', body: JSON.stringify(opts) })
  if (r.mode === 'HTML' && r.html) { printHtml(r.html); return 'Opened the print dialog.' }
  return 'Sent to the printer.'
}
