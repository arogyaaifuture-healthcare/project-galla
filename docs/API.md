# Galla API: how to read it and test it

## The API page
Open `https://<your app address>/api-docs/` (the same address as the app, then `/api-docs/`).
1. Use the dark bar at the top: email, password, role, **Sign in**. The token is filled into the Authorize box for you (it lasts about 15 minutes; sign in again when calls start answering 401).
2. Pick a group (Orders, Menu, Reports, Accounting, Ask Galla, Own ordering link, ...), open an operation, press **Try it out**, fill the fields, **Execute**.
3. Every operation says which roles may call it and whether it needs an active subscription.

Things to know:
- **Calls are real.** They run against the restaurant you sign in with. Use a test restaurant for anything that changes data.
- The page shows the API as of the last build: `docs/openapi.json`, which a test keeps equal to the code. It is not served live from the server, because the live server keeps its own description switched off (`springdoc` is disabled in production on purpose).
- The page is a set of plain files in `frontend/public/api-docs/` and makes no outside requests. To take it off the internet, delete that folder.
- Not a login for platform admins: `/api/v1/platform/**` uses a separate sign-in (`/api/v1/platform/auth/login`). Paste that token into Authorize by hand.

## Keeping it current
After changing an endpoint: run the backend test `OpenApiContractTest` with `-Dgalla.openapi.write=true`, commit `docs/openapi.json`, then in `tools/gen-api` run `npm run gen`. That one command regenerates the frontend types **and** copies the description into the API page. The frontend test `apiDocs.test.ts` fails if the page is out of date.

The group, one-line summary, roles and subscription rule of every operation are written automatically from the code (`app.galla.apidocs.OperationDocs`), so a new endpoint is never undocumented. To say more about one endpoint, put `@Operation(summary = "...", description = "...")` on it; your text is kept and the roles line is added under it.

## Conventions
- JSON everywhere. Errors: `{ "code": "...", "message": "..." }`.
- 401 not signed in, 403 wrong role or subscription ended, 404 not found (also for another restaurant's ids), 409 not allowed in the current state, 422 input problem, 429 too many requests.
- Money and quantities are strings (`"125.50"`). Dates `YYYY-MM-DD`. Times ISO-8601 in UTC.
- `/api/v1/public/**` needs no sign-in and is rate limited per caller.

## Load testing
See `tools/loadtest/README.md` (10,000-request script, one command, no install).
