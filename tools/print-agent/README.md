# Galla print agent

A tiny program for the counter PC. It collects bills and kitchen tickets that Galla queued and prints them on thermal printers connected to the network, without the browser print dialog.

1. In Galla, open **Settings → Printers → Print agents**, add an agent and copy its token (it is shown once).
2. On the PC (Node 18 or newer installed), run:
   ```
   GALLA_URL=https://<your Galla API address> GALLA_AGENT_TOKEN=galla_agt_... node agent.mjs
   ```
   On Windows PowerShell: `$env:GALLA_URL="..."; $env:GALLA_AGENT_TOKEN="..."; node agent.mjs`
3. Add a printer in Galla with connection **Print agent**, choose this agent and enter the printer address, for example `tcp://192.168.1.50:9100`.
4. Press **Test print**.

Failed jobs are tried again up to 5 times; after that they show as failed in the queue and the owner can retry them. USB printers are not supported by this agent: connect the printer to the network, or keep using browser printing.

## Printing with no internet (loopback mode)

The agent can also print straight from the browser on the same PC, so bills and kitchen tickets print when the internet is down. Add these before `node agent.mjs`:

```
GALLA_LOCAL_TOKEN=<16 or more characters you choose>
GALLA_ALLOWED_ORIGINS=https://<your Galla address>
GALLA_BILL_PRINTER=tcp://192.168.1.50:9100
GALLA_KOT_PRINTER=tcp://192.168.1.51:9100
```

Optional: `GALLA_LOCAL_PORT` (default 9171), `GALLA_PRINT_COLUMNS` (default 42). Then paste the same token in Galla at **Settings → Printing without internet** on that counter and press *Save and test*.

Safety: it listens on 127.0.0.1 only, needs the token on every request, refuses any website other than `GALLA_ALLOWED_ORIGINS`, accepts only bills and kitchen tickets as lines of text, and never tells the page where the printers are. Tests: `node --test tools/print-agent/agent.test.mjs`.
