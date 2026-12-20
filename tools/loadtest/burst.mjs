#!/usr/bin/env node
// Galla burst load test: sends a fixed number of requests (default 10,000) with a fixed number in flight (default 100) and prints the result.
// Needs only Node 18 or newer. No install. Reads only: it never creates, changes or deletes anything.
//
//   Check the tool itself first (starts a tiny fake server on this machine):
//     node tools/loadtest/burst.mjs --selftest
//
//   Real run against a STAGING copy (a counter's polling screens, signed in):
//     BASE=https://staging.example/api/v1 EMAIL=owner@example.com PASSWORD='...' OUTLET=<outlet-uuid> ALLOW_REMOTE=1 node tools/loadtest/burst.mjs
//
//   Public pages only (no sign-in; tests the front door, the proxy and rate limits):
//     BASE=https://staging.example/api/v1 MODE=public ALLOW_REMOTE=1 node tools/loadtest/burst.mjs
//
// Settings (environment variable or --name=value): BASE, EMAIL, PASSWORD, ROLE (OWNER), OUTLET, MODE (counter|public), TOTAL (10000), CONCURRENCY (100),
// TIMEOUT_MS (15000), MAX_ERROR_RATE (0.01), MAX_P95_MS (800), ALLOW_REMOTE (1 to allow a non-local address), OUT (loadtest-result.json).
import http from 'node:http'
import { writeFileSync } from 'node:fs'

const args = Object.fromEntries(process.argv.slice(2).filter((a) => a.startsWith('--')).map((a) => { const [k, v] = a.slice(2).split('='); return [k.toUpperCase().replace(/-/g, '_'), v ?? '1'] }))
const get = (k, d) => args[k] ?? process.env[k] ?? d
const num = (k, d) => { const n = Number(get(k, d)); if (!Number.isFinite(n) || n <= 0) { console.error(`${k} must be a positive number`); process.exit(2) } return n }

let server = null
if (get('SELFTEST')) server = await startFakeServer()
const BASE = (server ? `http://127.0.0.1:${server.address().port}/api/v1` : get('BASE', '')).replace(/\/+$/, '')
const MODE = get('MODE', 'counter'), TOTAL = num('TOTAL', 10000), CONC = Math.min(num('CONCURRENCY', 100), TOTAL), TIMEOUT = num('TIMEOUT_MS', 15000)
const MAX_ERR = Number(get('MAX_ERROR_RATE', '0.01')), MAX_P95 = num('MAX_P95_MS', 800), OUT = get('OUT', 'loadtest-result.json')
const OUTLET = get('OUTLET', server ? 'selftest-outlet' : '')

if (!BASE) { console.error('Set BASE, for example BASE=https://staging.example/api/v1  (or run with --selftest to check this tool).'); process.exit(2) }
if (!['counter', 'public'].includes(MODE)) { console.error('MODE must be counter or public'); process.exit(2) }
const host = new URL(BASE).hostname
const local = ['localhost', '127.0.0.1', '::1', '[::1]'].includes(host)
if (!local && get('ALLOW_REMOTE') !== '1') {
  console.error(`Refusing to send ${TOTAL} requests to ${host}. If that is a STAGING copy you are allowed to load, run again with ALLOW_REMOTE=1.\nDo not point this at a live restaurant's server during service hours.`)
  process.exit(2)
}
if (MODE === 'counter' && !OUTLET) { console.error('MODE=counter needs OUTLET=<outlet id> (and EMAIL and PASSWORD).'); process.exit(2) }

async function timed(url, init) {
  const ctl = new AbortController(); const timer = setTimeout(() => ctl.abort(), TIMEOUT); const t0 = performance.now()
  try { const r = await fetch(url, { ...init, signal: ctl.signal }); await r.arrayBuffer(); return { status: r.status, ms: performance.now() - t0 } }
  catch (e) { return { status: 0, ms: performance.now() - t0, error: e.name === 'AbortError' ? 'timeout' : (e.cause?.code || e.name) } }
  finally { clearTimeout(timer) }
}

let headers = {}
if (MODE === 'counter') {
  if (!server && (!get('EMAIL') || !get('PASSWORD'))) { console.error('MODE=counter needs EMAIL and PASSWORD (use MODE=public for no sign-in).'); process.exit(2) }
  const r = await fetch(`${BASE}/auth/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email: get('EMAIL', 'a@b.c'), password: get('PASSWORD', 'x'), role: get('ROLE', 'OWNER') }) })
  if (!r.ok) { console.error(`Sign in failed (${r.status}). Check EMAIL, PASSWORD and ROLE. Too many tries can also lock the account for a while.`); process.exit(2) }
  headers = { Authorization: `Bearer ${(await r.json()).accessToken}` }
}

// What a counter screen asks for, in about the proportions the app uses. Reads only.
const MIX = MODE === 'public' ? [['public config', 100, '/public/config']] : [
  ['open orders', 30, `/orders?outletId=${OUTLET}&status=OPEN`], ['billed orders', 15, `/orders?outletId=${OUTLET}&status=BILLED`], ['kitchen board', 20, `/kitchen/board?outletId=${OUTLET}`],
  ['tables', 20, `/floor/tables?outletId=${OUTLET}`], ['daily sales', 10, `/reports/daily-sales?outletId=${OUTLET}`], ['menu for billing', 5, `/catalog/pos?outletId=${OUTLET}`]]
const pool = MIX.flatMap(([name, w, path]) => Array(w).fill({ name, path }))
const results = new Array(TOTAL); let next = 0, done = 0

console.log(`Sending ${TOTAL} requests to ${host}, ${CONC} at a time (${MODE} mode)...`)
const started = performance.now()
async function worker() {
  for (;;) {
    const i = next++; if (i >= TOTAL) return
    const pick = pool[i % pool.length]            // a fixed rotation, so every run asks for the same mix
    const r = await timed(BASE + pick.path, { headers })
    results[i] = { ...r, name: pick.name }
    if (++done % 1000 === 0) console.log(`  ${done} done...`)
  }
}
await Promise.all(Array.from({ length: CONC }, worker))
const seconds = (performance.now() - started) / 1000
if (server) server.close()

const pct = (sorted, p) => sorted.length ? sorted[Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1)] : 0
const stats = (rows) => { const s = rows.map((r) => r.ms).sort((a, b) => a - b); return { count: rows.length, avg: s.reduce((a, b) => a + b, 0) / (s.length || 1), p50: pct(s, 50), p90: pct(s, 90), p95: pct(s, 95), p99: pct(s, 99), max: s[s.length - 1] ?? 0 } }
const ok = results.filter((r) => r.status >= 200 && r.status < 300), limited = results.filter((r) => r.status === 429), failed = results.filter((r) => r.status === 0 || r.status >= 500), other = results.filter((r) => !ok.includes(r) && !limited.includes(r) && !failed.includes(r))
const byStatus = {}; for (const r of results) { const k = r.status === 0 ? `network:${r.error}` : String(r.status); byStatus[k] = (byStatus[k] || 0) + 1 }
const all = stats(ok.length ? ok : results), errorRate = (failed.length + other.length) / TOTAL
const f = (n) => n.toFixed(0).padStart(6) + ' ms'
console.log(`\n=== Result ===\nTime taken        ${seconds.toFixed(1)} s\nRequests/second   ${(TOTAL / seconds).toFixed(0)}\nSucceeded (2xx)   ${ok.length} (${((ok.length / TOTAL) * 100).toFixed(2)}%)\nRate limited 429  ${limited.length}${limited.length ? '   <- the server protected itself; slow down or raise the limit if this is expected traffic' : ''}\nServer/network    ${failed.length}\nOther (4xx)       ${other.length}\nStatuses          ${JSON.stringify(byStatus)}`)
console.log(`\nSpeed of the successful requests\n  average ${f(all.avg)}   median ${f(all.p50)}   90% ${f(all.p90)}   95% ${f(all.p95)}   99% ${f(all.p99)}   slowest ${f(all.max)}`)
console.log('\nBy screen          count   95% ms   errors')
const per = {}
for (const [name] of MIX) { const rows = results.filter((r) => r.name === name); const good = rows.filter((r) => r.status >= 200 && r.status < 300); per[name] = { ...stats(good.length ? good : rows), errors: rows.length - good.length }
  console.log(`  ${name.padEnd(16)} ${String(rows.length).padStart(6)}   ${per[name].p95.toFixed(0).padStart(6)}   ${per[name].errors}`) }
const pass = errorRate <= MAX_ERR && all.p95 <= MAX_P95 && limited.length === 0
console.log(`\n${pass ? 'PASS' : 'DID NOT PASS'}: errors ${(errorRate * 100).toFixed(2)}% (limit ${(MAX_ERR * 100).toFixed(2)}%), 95% speed ${all.p95.toFixed(0)} ms (limit ${MAX_P95} ms)${limited.length ? `, ${limited.length} rate limited` : ''}`)
writeFileSync(OUT, JSON.stringify({ at: new Date().toISOString(), base: host, mode: MODE, total: TOTAL, concurrency: CONC, seconds, requestsPerSecond: TOTAL / seconds, byStatus, overall: all, perScreen: per, errorRate, pass }, null, 2))
console.log(`Numbers saved in ${OUT}. Send me this file and the server's CPU and database connection figures from the same minutes.`)
process.exit(pass || server ? 0 : 1)

// A stand-in for the API so the tool can be checked with no server: sign-in plus slow-ish JSON answers.
async function startFakeServer() {
  const s = http.createServer((req, res) => {
    const done = () => { res.writeHead(200, { 'Content-Type': 'application/json' }); res.end(req.url.includes('/auth/login') ? '{"accessToken":"fake"}' : JSON.stringify(Array(20).fill({ id: 'x', total: '125.50' }))) }
    if (req.method === 'POST') { req.resume(); req.on('end', done); return }
    setTimeout(done, 2 + Math.random() * 18)
  })
  await new Promise((r) => s.listen(0, '127.0.0.1', r)); return s
}
