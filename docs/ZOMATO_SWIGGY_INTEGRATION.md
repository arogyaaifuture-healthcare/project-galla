# Zomato and Swiggy integration: decision, access checklist and build plan

Status: proposal for the owner. It builds on TECHNICAL_PLAN.md §27.A (aggregator framework, V015 tables already migrated) and Phase 6. Nothing here changes the CI/CD workflows, `deploy/`, Docker or Cloudflare/AWS configuration.

## 1. Is it a good decision?
**Yes, as a staged plan; no, as "wait until we are connected".**

- **Why it matters:** many Indian restaurants take a large share of orders from Zomato and Swiggy. Petpooja is integrated with both, so a restaurant that lives on delivery orders will compare us on this first. For those restaurants it is a real sales blocker.
- **Why it is not a blocker for everyone:** dine-in, takeaway and QR-table restaurants (the main Galla user so far) do not need it. Galla already has manual partner-order entry (plan 20.3), so a delivery-heavy restaurant can use Galla today by typing the platform order in.
- **The risk is access, not code.** Neither platform lets any software simply connect. Both need approval as an integration partner, and the approval is slow (see section 2). Building the whole adapter without approved access risks wasted effort because the real fields, deadlines and reject codes come only from their private documentation.
- **So the plan is:** (1) build the provider-neutral framework now, tested against a fake platform, which needs no approval; (2) start the access request in parallel; (3) plug in the real adapter when documentation arrives; (4) pilot on one outlet before any other restaurant.
- **Other risks to accept knowingly:** a bad integration costs the restaurant money (missed accept window, wrong items, duplicate orders); platform rules and fees change; we depend on a third party being up. The plan keeps a manual fallback, an off-by-default switch per outlet, and a pilot step for these reasons.

## 2. Routes to get access (what I found, with confidence)
| Route | What it is | Reported requirements and time | Notes |
|---|---|---|---|
| A. Direct partner | We apply to each platform as a POS integration partner and build to its API | One vendor blog quotes Zomato's published prerequisites as 500+ restaurants onboarded or 50,000 orders a month, 24x7 on-call answered within 10 minutes, very high uptime, plus an ISO certificate or VAPT report; says Swiggy's bar is higher and unpublished; says 3 to 4 quarters | Zomato's own developer pages could not be opened by me (they block automated access), so these numbers are **second-hand and must be confirmed with Zomato**. A new product with few restaurants may not meet the volume bar yet |
| B. Middleware hub | A company that already has both platforms' approvals gives us one API | A quarter or more to be accepted as a POS partner, per the same blog | Faster to market, but we pay and depend on them; one adapter covers both platforms |
| C. Pass-through gateway | A company forwards the platforms' messages | The same blog (a vendor selling this) quotes about ₹24,999 plus GST once and ₹3,499 to ₹4,999 plus GST per outlet per year, Zomato often within a day after a checklist, Swiggy depending on Swiggy | **Vendor claims, unverified, and the author sells this product.** Get written quotes from more than one company |

**Recommendation:** start with B or C for speed (one adapter, both platforms, no volume bar for us), keep the adapter interface so a direct adapter can be added later once volumes meet the platforms' bar. Choose the vendor only after written quotes, an API document review, and a reference call with an existing POS customer.

## 3. What to request and prepare (owner actions)
**From the platforms or middleware (ask in writing):**
1. The integration/partner programme application and its forms; the eligibility criteria in writing (outlet or order minimums, certificates).
2. Sandbox or test credentials and the full API document (order push/webhook, accept/reject, prepare/ready/dispatch, cancel, menu and availability push, store open/close).
3. The accept deadline per order, the reject-reason list, retry and ordering rules, rate limits.
4. How a restaurant authorises us per outlet (outlet or store ID, consent step).
5. Certification test cases, go-live checklist, support contacts and escalation time, fees and who bills them.
6. Settlement/payout file or API for reconciliation, and who collects and reports tax on platform orders (ask the accountant too).

**What the platforms will probably ask of us (prepare now, confirm the list with them):**
- Company registration and GST details, a business email and a named technical contact.
- A security statement or test report (ISO certificate or VAPT report was mentioned); the VAPT can be commissioned from a testing firm.
- A public HTTPS address for webhooks (the existing backend domain) and, if they require it, a **fixed outbound IP** (an EC2 Elastic IP) for whitelisting.
- An uptime and incident story: monitoring, on-call number, support hours.
- A privacy policy and data-handling note (customer names, phones and addresses arrive in orders; plan §28.D already sets retention of raw payloads to 90 days).
- One or two pilot restaurants that already have accounts and agree to the test.

## 4. What we build now (no approval needed) and what waits
Everything is behind an off-by-default per-outlet switch, new routes only, no change to existing screens or deploy files.

| Slice (one PR each) | Content | Needs approval? |
|---|---|---|
| 1 | Integration accounts: create/list/disable, encrypted credentials (write-only, never returned), audit log | No |
| 2 | Idempotent order inbox and the status machine (plan 27.A.1 and 27.A.3), status event log, SLA expiry | No |
| 3 | Item mapping ("Mapping needed"), intake decision and auto-accept into an ordinary PARTNER order with KOT | No |
| 4 | Webhook endpoint with signature check and a fake platform (`provx`) plus contract tests, outbound job worker with retries | No |
| 5 | Screens: Integrations settings, Online orders inbox with accept/reject and timers, Mapping needed, store Open/Paused; alerts and sound | No |
| 6 | Reconciliation report and CSV | No |
| 7 | **Real adapter** (Zomato and/or Swiggy, or the middleware's API) | **Yes: documentation and credentials** |
| 8 | Supervised pilot on one outlet, then rollout | Yes |

**Status (7 Dec 2026): slices 1 to 6 are built, tested and merged**, screens included (slice 5 was brought forward and the reconciliation screens followed slice 6). Slices 7 and 8 wait for the owner. Browser E2E 51 to 55 against the fake are not yet written. Details and the owner's to-do list are in `PENDING.md`.

Acceptance follows plan Phase 6: the IG, DB, API and webhook tests, and E2E 51 to 55 against the fake, before any real adapter is switched on.

## 5. Honest limits
- No platform's real API, fees, deadlines or approval rules are verified here; the numbers in section 2 are second-hand.
- Until slice 7 passes the platform's own certification, Galla must not be described to restaurants as "integrated with Zomato/Swiggy".
- Galla's menu prices and tax profiles always win over a platform's totals (plan 27.A.1 rule 4); commission and settlement figures are stored as reported.

## 6. Decisions I need from the owner
1. Route: B/C first (recommended) or direct only?
2. Who applies (company name, GST, technical contact), and which pilot restaurant?
3. Approve building slices 1 to 6 now.

## Sources (read 5 Dec 2026)
- Restrologic, "Swiggy and Zomato API integration: 3 options" (vendor blog): https://restrologic.com/blog/swiggy-zomato-api-integration-options
- Swizzle, "Swiggy Zomato POS integration: the complete 2026 guide" (vendor blog): https://swizzle.co.in/swiggy-zomato-pos-integration-the-complete-2026-guide-for-restaurant-owners/
- Zomato's developer integration pages exist at https://www.zomato.com/developer/integration/docs/ but could not be read here; read them directly.
