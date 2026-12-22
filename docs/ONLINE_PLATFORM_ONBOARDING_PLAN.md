# Plan: getting Zomato and Swiggy orders into Galla

Status today: Galla has the whole receiving side working against a fake platform (inbox, accept/reject, mapping of dishes, reconciliation, status back to the platform). What is missing is permission to talk to the real platforms. Until that exists, Galla must not be described to restaurants as "integrated with Zomato/Swiggy"; staff can still type partner orders in by hand.

## What we found (from public pages, not from Zomato or Swiggy themselves; check before relying on it)
- Zomato's POS integration API is given on request to vendors who meet entry rules. One vendor guide ([LimeTray](https://limetray.com/blog/zomato-swiggy-api-online-ordering-integrations-guide/)) lists them as: at least 500 restaurants onboarded or 50,000 orders a month, 100% of Zomato's critical feature list, a 24x7 on-call channel answering in under 10 minutes, and 99.999% uptime. Zomato decides.
- Swiggy's developer portal is for approved "integration partners"; no public rules or documents. Its newer Builders Club is for apps and AI agents, not POS.
- A single restaurant cannot use either API directly. Restaurants connect through a POS or a middleware company that already has access.
- No fee for API access is published; the vendor sets its own price.

## So the realistic route is a middleware partner, not a direct application
| Step | Who | What | Output |
|---|---|---|---|
| 1 | Owner | Shortlist 2 to 3 order-aggregation middleware companies that already hold Zomato and Swiggy access and offer an API or webhook to POS vendors. Ask each: price per outlet, whether they accept a new POS vendor, sandbox, order and menu APIs, status callbacks, who handles menu sync, support SLA. | Quote and technical document |
| 2 | Owner | Pick one; sign; get sandbox keys. | Keys (set on the server only, never in chat or code) |
| 3 | Claude | Build the adapter for that partner's API behind our existing `AdapterRegistry` (the fake adapter shows the shape): inbound webhook, accept/reject, ready, dispatched, cancel, menu and stock toggles. About 1 to 2 weeks of work once documents arrive. | Adapter plus tests against the partner sandbox |
| 4 | Both | One pilot restaurant: real orders for two weeks, daily reconciliation (`DefaultReconciliationService`), fix mismatches. | Pilot report |
| 5 | Owner | Switch on per outlet from Online orders settings; update the website wording only after step 4 passes. | Public launch |
| Later | Owner | When volume justifies it, apply to Zomato directly (rules above). | Direct access |

## What Galla already has that the partner route needs
Inbox with sound and badge; accept or reject with reason and prep time; item mapping screen; auto-reject when closed; reconciliation report; status updates out; per-outlet switch; audit log; webhook signature check and idempotency.

## What to ask the partner (checklist)
1. Do you take a new POS vendor, and what is the commission or per-outlet fee? 2. Is there a sandbox and how long to certify? 3. Order push: webhook or polling, retry rules, signature method. 4. Menu sync: do you push our menu or must the restaurant keep it on their side? 5. Status API: accept, preparing, ready, picked up, cancel (who can cancel). 6. Item and stock toggle API. 7. Settlement and refund data (we need it for accounting). 8. Support hours and escalation path.

## Meanwhile (no approval needed)
- Manual entry of partner orders stays available.
- Push restaurants to the own ordering link (no commission): guest sees progress, owner gets an alert if nobody answers.
