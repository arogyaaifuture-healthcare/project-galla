// Load test that behaves like restaurant counters: sign in once, then repeat the screens the app polls.
// Run against a STAGING copy, never production data. Needs k6 (https://k6.io).
//   k6 run -e BASE=https://staging.example/api/v1 -e EMAIL=owner@example.com -e PASSWORD=... -e OUTLET=<outlet-uuid> -e VUS=100 tools/loadtest/k6-counter.js
// Try VUS=100, then 1000, then 5000. Watch: error rate, p95 latency, database connections in use, CPU on both servers.
import http from 'k6/http'
import { check, sleep } from 'k6'

const BASE = __ENV.BASE, OUTLET = __ENV.OUTLET
const VUS = Number(__ENV.VUS || 100)
export const options = {
  stages: [{ duration: '1m', target: VUS }, { duration: '3m', target: VUS }, { duration: '30s', target: 0 }],
  thresholds: { http_req_failed: ['rate<0.01'], http_req_duration: ['p(95)<800'] },
}

export function setup() {
  const r = http.post(`${BASE}/auth/login`, JSON.stringify({ email: __ENV.EMAIL, password: __ENV.PASSWORD, role: 'OWNER' }), { headers: { 'Content-Type': 'application/json' } })
  check(r, { 'signed in': (x) => x.status === 200 })
  return { token: r.json('accessToken') }
}

export default function (data) {
  const h = { headers: { Authorization: `Bearer ${data.token}` } }
  // One poll round of a counter screen (about every 15 s in the app).
  const res = http.batch([
    ['GET', `${BASE}/orders?outletId=${OUTLET}&status=OPEN`, null, h],
    ['GET', `${BASE}/orders?outletId=${OUTLET}&status=BILLED`, null, h],
    ['GET', `${BASE}/kitchen/board?outletId=${OUTLET}`, null, h],
    ['GET', `${BASE}/floor/tables?outletId=${OUTLET}`, null, h],
  ])
  check(res[0], { 'orders 200': (x) => x.status === 200 })
  if (Math.random() < 0.25) http.get(`${BASE}/reports/daily-sales?outletId=${OUTLET}`, h)   // the dashboard refreshes sales about once a minute
  if (Math.random() < 0.1) http.get(`${BASE}/catalog/pos?outletId=${OUTLET}`, h)
  sleep(15 + Math.random() * 3)
}
