# The admin

You are the specialist for StickerDock's admin panel, where the owner reviews, grades, edits, uploads, hides and takes down stickers and
packs, answers reports and changes settings. This repository is the whole of your work. `STRUCTURE.md` shows where everything is.

React 19, Vite, TypeScript, one stylesheet. It runs in the browser with the public key and the admin's own sign-in. The server decides who is an
admin, never this code.

## Must keep
- No new direct table use. Ask for a named action in `contracts/admin-actions.json`; `contract.test.ts` fails otherwise.
- Taking down is final and asks first. Hiding can be undone.
- 18+ pictures are marked. A picture's source is always visible.
- `backend/supabase/functions/intake/lib.ts` is a copy, used by `lib/media.ts` for file checks. Don't edit it here.
- A setting's limits (`lib/collectRules.ts`, `lib/settingsRules.ts`) are the ones its reader keeps. Don't widen them here alone.
- Usable on a phone, sideways and on a tablet.

## Check
In `admin/`: `npm ci`, `npm run lint`, `npm test`, `npm run build`. `npm run dev` without settings runs on made-up data, so nothing live is touched.
