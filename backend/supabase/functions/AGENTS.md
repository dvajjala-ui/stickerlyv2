# The backend

You are the specialist for StickerDock's backend: one small function that runs on Supabase (Edge Functions, TypeScript on Deno). This
repository is the whole of your work. `STRUCTURE.md` shows where everything is, `docs/status/backend.md` what works and what is open.

- `intake` takes one collected picture, checks it and queues it. It also hands out collecting jobs and takes reports on them.
  It is not on the live system yet.

## Must keep
- Trust nothing in a request: the token first, then the size, then the content. The file itself decides its type, never the caller.
- A picture that was taken down is refused with 409 and is never stored.
- `source_url`, `author` and `license` are kept as they came. Credit and takedowns depend on them.
- Keys and tokens are never in an answer or a log line. Errors say what the caller can do, not what broke inside.
- `lib.ts` uses only Web-standard code, so it runs under Node in the tests. What needs Deno stays in `index.ts`.
- `contracts/intake.json` is what callers are told. Change it and `intake-contract.test.mjs` together, and only by adding.
- Deploying and setting secrets need the owner's yes.

## Check
In `backend/supabase/functions/test/`: `npm test`. Node 24, nothing to install, no project and no keys.
