#!/usr/bin/env node
// Galla print agent: runs on the counter PC, takes print jobs from Galla and sends them to thermal printers on the network (port 9100).
// Needs only Node 18 or newer. No packages to install.
//   GALLA_URL=https://api.galla.org.in  GALLA_AGENT_TOKEN=galla_agt_...  node agent.mjs
import net from 'node:net'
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
  for (;;) {
    try { await runOnce(base, token) } catch (e) { console.error(e.message); if (e.fatal) process.exit(1) }
    await new Promise((r) => setTimeout(r, 2000))
  }
}
