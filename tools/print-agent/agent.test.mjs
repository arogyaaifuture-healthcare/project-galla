// Run: node --test tools/print-agent
import test from 'node:test'
import assert from 'node:assert/strict'
import { createLocalServer, encodeDocument } from './agent.mjs'

const TOKEN = 'local-token-1234567890'
const ORIGIN = 'https://app.galla.org.in'
async function start(over = {}) {
  const sent = []
  const server = createLocalServer({ token: TOKEN, origins: [ORIGIN], printers: { BILL: 'tcp://10.0.0.5:9100', KOT: 'tcp://10.0.0.6:9100' }, send: async (a, b) => { if (over.fail) throw new Error('down'); sent.push({ a, b }) }, log: () => {}, ...over })
  await new Promise((r) => server.listen(0, '127.0.0.1', r))
  const base = `http://127.0.0.1:${server.address().port}`
  return { base, sent, close: () => new Promise((r) => server.close(r)) }
}
const doc = { type: 'BILL', lines: [{ left: 'Spice Hut', align: 'center', bold: true }, { left: 'Paneer', right: '210.00' }] }
const post = (base, body, headers = {}) => fetch(base + '/print', { method: 'POST', headers: { Origin: ORIGIN, 'X-Galla-Print-Token': TOKEN, 'Content-Type': 'application/json', ...headers }, body: typeof body === 'string' ? body : JSON.stringify(body) })

test('prints a bill to the BILL printer and a kot to the KOT printer', async () => {
  const s = await start()
  assert.equal((await post(s.base, doc)).status, 200)
  assert.equal((await post(s.base, { type: 'KOT', lines: [{ left: '2 x Tea' }] })).status, 200)
  assert.deepEqual(s.sent.map((x) => x.a), ['tcp://10.0.0.5:9100', 'tcp://10.0.0.6:9100']); await s.close()
})
test('refuses a wrong or missing token', async () => {
  const s = await start()
  assert.equal((await post(s.base, doc, { 'X-Galla-Print-Token': 'nope' })).status, 401)
  assert.equal((await post(s.base, doc, { 'X-Galla-Print-Token': '' })).status, 401); assert.equal(s.sent.length, 0); await s.close()
})
test('refuses another website, and a request with no origin', async () => {
  const s = await start()
  assert.equal((await post(s.base, doc, { Origin: 'https://evil.example' })).status, 403)
  const r = await fetch(s.base + '/print', { method: 'POST', headers: { 'X-Galla-Print-Token': TOKEN }, body: JSON.stringify(doc) }); assert.equal(r.status, 403); assert.equal(s.sent.length, 0); await s.close()
})
test('answers the browser preflight only for the allowed origin', async () => {
  const s = await start()
  const ok = await fetch(s.base + '/print', { method: 'OPTIONS', headers: { Origin: ORIGIN } }); assert.equal(ok.status, 204); assert.equal(ok.headers.get('access-control-allow-origin'), ORIGIN); assert.equal(ok.headers.get('access-control-allow-private-network'), 'true')
  assert.equal((await fetch(s.base + '/print', { method: 'OPTIONS', headers: { Origin: 'https://evil.example' } })).status, 403); await s.close()
})
test('accepts only BILL and KOT as lines of text, within limits', async () => {
  const s = await start()
  for (const bad of [{ type: 'RAW', lines: [{ left: 'x' }] }, { type: 'BILL' }, { type: 'BILL', lines: [] }, { type: 'BILL', lines: Array(301).fill({ left: 'x' }) }, { type: 'BILL', lines: ['x'] }]) assert.equal((await post(s.base, bad)).status, 422)
  assert.equal((await post(s.base, 'not json')).status, 400)
  assert.equal((await post(s.base, ' '.repeat(70 * 1024))).status, 413); assert.equal(s.sent.length, 0); await s.close()
})
test('never tells the page where the printers are', async () => {
  const s = await start(); const h = await fetch(s.base + '/health', { headers: { Origin: ORIGIN, 'X-Galla-Print-Token': TOKEN } })
  assert.deepEqual(await h.json(), { ok: true, printers: { BILL: true, KOT: true } })
  const f = await start({ fail: true }); const r = await post(f.base, doc); assert.equal(r.status, 502); const text = JSON.stringify(await r.json()); assert.ok(!text.includes('10.0.0')); await s.close(); await f.close()
})
test('says so when no printer is set for that document', async () => {
  const s = await start({ printers: { BILL: 'tcp://10.0.0.5:9100' } }); assert.equal((await post(s.base, { type: 'KOT', lines: [{ left: 'x' }] })).status, 409); await s.close()
})
test('encodes lines into ESC/POS: init, columns, right-aligned amount, cut', () => {
  const b = encodeDocument(doc, 20); const text = b.toString('latin1')
  assert.deepEqual([...b.subarray(0, 2)], [0x1b, 0x40]); assert.ok(text.includes('Paneer' + ' '.repeat(9) + '210.00\n') === false && text.includes('Paneer' + ' '.repeat(8) + '210.00\n')); assert.deepEqual([...b.subarray(-4)], [0x1d, 0x56, 0x42, 0x00])
})
test('replaces the rupee sign and control characters, so nothing can inject commands', () => {
  const b = encodeDocument({ type: 'KOT', lines: [{ left: '₹ 5\x1b@\x1dV' }] }, 40).toString('latin1')
  const body = b.slice(2, b.length - 8); assert.ok(body.includes('Rs. 5?@?V')); assert.ok(!body.includes('\x1b@') && !body.includes('\x1dV'))
})
