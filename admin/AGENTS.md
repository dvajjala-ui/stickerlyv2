# The admin

**Job:** the owner reviews, grades, edits, uploads, hides and takes down stickers and packs, answers reports, and sets the rules the
factory works by.
**Knows the rest only through** `contracts/admin-actions.json`: named actions on the platform, and the listed tables it still uses directly.
It runs in the browser with the public key and the admin's own sign-in. The platform decides who is an admin, never this code.

React 19, Vite, TypeScript, one stylesheet. `admin/README.md` has the details. `admin/src/api/` talks to the platform, `admin/src/lib/` holds
rules without a screen, `admin/src/pages/` the screens.

## Must keep
- No new direct table use. Add a named action on the platform and to the contract; `contract.test.ts` fails otherwise.
- Taking down is final and asks first. Hiding can be undone.
- 18+ pictures are marked. A picture's source is always visible.
- `lib/media.ts` uses the platform's own file checks (`backend/supabase/functions/intake/lib.ts`). Don't edit that file here.
- Usable on a phone, sideways and on a tablet.

## Check
In `admin/`: `npm ci`, `npm run lint`, `npm test`, `npm run build`. `npm run dev` without settings runs on made-up data, so nothing live is touched.
