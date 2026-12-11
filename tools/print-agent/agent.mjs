#!/usr/bin/env node
// Galla print agent: runs on the counter PC, takes print jobs from Galla and sends them to thermal printers on the network (port 9100).
// Needs only Node 18 or newer. No packages to install.
//   GALLA_URL=https://api.galla.org.in  GALLA_AGENT_TOKEN=galla_agt_...  node agent.mjs
import http from 'node:http'
import net from 'node:net'
import { timingSafeEqual } from 'node:crypto'
import { pathToFileURL } from 'node:url'

export function parseAddress(address) {
  const m = /^tcp:\/\/([A-Za-z0-9.-]+):(\d{2,5})$/.exec(address ?? '')
  if (!m) return null
  const port = Number(m[2])
  return port > 0 && port < 65536 ? { host: m[1], port } : null
}

/** Sends the bytes to a network printer. Resolves when they were handed over, rejects with a message a person can read. */
export function sendToPrinter(address, bytes, timeoutMs = 8000) {
  const a = parseAddress(address)
  if (!a) return Promise.reject(new Error(address?.startsWith('usb:') ? 'USB printers are not supported by this agent; use a network printer or its IP address' : `Printer address "${address ?? ''}" is not valid`))
  return new Promise((resolve, reject) => {
    const socket = net.connect({ host: a.host, port: a.port })
    const fail = (e) => { socket.destroy(); reject(new Error(`Could not reach the printer at ${a.host}:${a.port} (${e.code ?? e.message})`)) }
    socket.setTimeout(timeoutMs, () => fail(new Error('timed out')))
    socket.once('error', fail)
    socket.once('connect', () => socket.end(bytes, () => resolve()))
    socket.once('close', () => resolve())
  })
}

// ---- Loopback mode (plan 24.8): the browser on this PC prints straight to this agent with no internet.
// Only the two document types BILL and KOT are accepted, as text lines (never raw bytes). The agent encodes ESC/POS itself,
// picks the printer from its own settings, and never tells the page where the printers are.
const MAX_LINES = 300, MAX_TEXT = 200, MAX_BODY = 64 * 1024
const clean = (s) => String(s ?? '').replace(/[^\x20-\x7E]/g, (c) => (c === '\u20B9' ? 'Rs.' : '?')).slice(0, MAX_TEXT)

/** Turns a PrintDocument ({type, lines:[{left,right,align,bold}]}) into ESC/POS bytes. Returns null when the document is not acceptable. */
export function encodeDocument(doc, columns = 42) {
  if (!doc || !['BILL', 'KOT'].includes(doc.type) || !Array.isArray(doc.lines) || doc.lines.length === 0 || doc.lines.length > MAX_LINES) return null
  const parts = [Buffer.from([0x1b, 0x40])]   // initialise
  for (const l of doc.lines) {
    if (!l || typeof l !== 'object') return null
    const left = clean(l.left), right = clean(l.right)
    const text = right ? left.slice(0, Math.max(1, columns - right.length - 1)).padEnd(columns - right.length) + right : (l.align === 'center' ? left.padStart(Math.floor((columns + left.length) / 2)) : left)
    parts.push(Buffer.from([0x1b, 0x45, l.bold ? 1 : 0]), Buffer.from(text.slice(0, columns) + '\n', 'latin1'))
  }
  parts.push(Buffer.from([0x1b, 0x45, 0, 0x0a, 0x0a, 0x0a, 0x1d, 0x56, 0x42, 0x00]))   // bold off, feed, partial cut
  return Buffer.concat(parts)
}

const same = (a, b) => { const x = Buffer.from(String(a ?? '')), y = Buffer.from(String(b)); return x.length === y.length && timingSafeEqual(x, y) }

/** The loopback listener. `origins` are the app addresses allowed to call it; `printers` maps BILL and KOT to printer addresses (tcp://host:9100). */
export function createLocalServer({ token, origins, printers, send = sendToPrinter, columns = 42, log = console.log }) {
  return http.createServer((req, res) => {
    const origin = req.headers.origin
    const allowed = typeof origin === 'string' && origins.includes(origin)
    const reply = (status, body) => {
      const headers = { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' }
      if (allowed) { headers['Access-Control-Allow-Origin'] = origin; headers['Vary'] = 'Origin' }
      res.writeHead(status, headers); res.end(body === undefined ? undefined : JSON.stringify(body))
    }
    if (!allowed) return reply(403, { error: 'ORIGIN_NOT_ALLOWED' })
    if (req.method === 'OPTIONS') {
      res.writeHead(204, { 'Access-Control-Allow-Origin': origin, 'Access-Control-Allow-Methods': 'POST, GET', 'Access-Control-Allow-Headers': 'Content-Type, X-Galla-Print-Token', 'Access-Control-Allow-Private-Network': 'true', 'Access-Control-Max-Age': '600', Vary: 'Origin' }); return res.end()
    }
    if (!same(req.headers['x-galla-print-token'], token)) return reply(401, { error: 'TOKEN_INVALID' })
    const path = (req.url ?? '').split('?')[0]
    if (req.method === 'GET' && path === '/health') return reply(200, { ok: true, printers: { BILL: !!printers.BILL, KOT: !!printers.KOT } })   // yes/no only, never an address
    if (req.method !== 'POST' || path !== '/print') return reply(404, { error: 'NOT_FOUND' })
    let size = 0; const chunks = []
    req.on('data', (c) => { size += c.length; if (size > MAX_BODY) { reply(413, { error: 'TOO_LARGE' }); req.destroy() } else chunks.push(c) })
    req.on('end', async () => {
      if (size > MAX_BODY) return
      let doc; try { doc = JSON.parse(Buffer.concat(chunks).toString('utf8')) } catch { return reply(400, { error: 'BAD_JSON' }) }
      const bytes = encodeDocument(doc, columns); if (!bytes) return reply(422, { error: 'DOCUMENT_INVALID' })
      const address = printers[doc.type]; if (!address) return reply(409, { error: 'NO_PRINTER_FOR_' + doc.type })
      try { await send(address, bytes); log(`printed ${doc.type} (local)`); reply(200, { ok: true }) } catch (e) { log(`local ${doc.type} failed: ${e.message}`); reply(502, { error: 'PRINTER_UNREACHABLE' }) }
    })
  })
}

async function call(base, token, path, body) {
  const res = await fetch(base + path, { method: 'POST', headers: { 'X-Agent-Token': token, 'Content-Type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) })
  if (res.status === 401) throw Object.assign(new Error('The server does not recognise this agent token. Create the agent again in Galla Settings.'), { fatal: true })
  if (!res.ok && res.status !== 204) throw new Error(`Server answered ${res.status}`)
  return res.status === 204 ? null : res.json()
}

export async function runOnce(base, token, send = sendToPrinter, log = console.log) {
  const jobs = await call(base, token, '/api/v1/agent/poll')
  for (const job of jobs) {
    try { await send(job.address, Buffer.from(job.payload, 'base64')); await call(base, token, `/api/v1/agent/jobs/${job.jobId}/result`, { ok: true }); log(`printed job ${job.jobId}`) }
    catch (e) { log(`job ${job.jobId} failed: ${e.message}`); await call(base, token, `/api/v1/agent/jobs/${job.jobId}/result`, { ok: false, error: String(e.message).slice(0, 300) }) }
  }
  return jobs.length
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  const base = (process.env.GALLA_URL ?? '').replace(/\/$/, ''); const token = process.env.GALLA_AGENT_TOKEN ?? ''
  if (!base || !token) { console.error('Set GALLA_URL and GALLA_AGENT_TOKEN first. See README.md.'); process.exit(2) }
  console.log(`Galla print agent running. Server: ${base}`)
  const localToken = process.env.GALLA_LOCAL_TOKEN ?? ''; const origins = (process.env.GALLA_ALLOWED_ORIGINS ?? '').split(',').map((x) => x.trim()).filter(Boolean)
  if (localToken) {
    if (localToken.length < 16 || origins.length === 0) { console.error('Local printing needs GALLA_LOCAL_TOKEN (16+ characters) and GALLA_ALLOWED_ORIGINS (the Galla address, e.g. https://app.galla.org.in).'); process.exit(2) }
    const port = Number(process.env.GALLA_LOCAL_PORT ?? 9171)
    createLocalServer({ token: localToken, origins, printers: { BILL: process.env.GALLA_BILL_PRINTER, KOT: process.env.GALLA_KOT_PRINTER }, columns: Number(process.env.GALLA_PRINT_COLUMNS ?? 42) }).listen(port, '127.0.0.1', () => console.log(`Local printing on 127.0.0.1:${port}`))
  }
  for (;;) {
    try { await runOnce(base, token) } catch (e) { console.error(e.message); if (e.fatal) process.exit(1) }
    await new Promise((r) => setTimeout(r, 2000))
  }
}
