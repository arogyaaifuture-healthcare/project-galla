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
