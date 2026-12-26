---
name: backend
description: How the backend behind the website works, in short. Use only for a task that changes what the website reads or reports.
---
# The backend, as far as the website needs it

**Stack:** a hosted Supabase project. Postgres read as REST (`/rest/v1`), functions called as `/rest/v1/rpc/<name>`, and public file storage. The
page calls it from the browser with the public key. There is no server of our own and no build step.

**What it answers** is all in `contracts/catalogue.json`.

## How things happen
- A pack appears once it is published and disappears when it is hidden or taken down. A shared `?pack=<id>` link can therefore point at a pack
  that is gone: say so kindly and show others.
- Pictures come from the public `stickers` bucket at `file_path`.
- `report_content` takes a report. Say whether it was sent, and let the visitor try again. Enough reports from different people hide an item.
- An empty answer or an error must leave a page that still explains the app and links to the terms.

## If the website needs something new
Write down the field, its type and why, as a change to the contract. It is added there first.
