# The website

**Job:** show published packs to anyone with a link, send them to the app, and hold the privacy, terms and support pages.
**Knows the rest only through** `contracts/catalogue.json`, read with the public key. It stores nothing about visitors.

Plain HTML, CSS and JavaScript, no build step. `site/index.html` is the shop window, `site/page.css` styles the text pages, and
`site/contact.js` holds the one contact address.

## Must keep
- 18+ packs hidden until the visitor turns them on. The Report link on every pack.
- Links that people already shared keep working: `?pack=<id>`.
- An iPhone is not offered the Android file.
- `privacy.html` and `terms.html` say what the app and the platform really do. The owner reads every change before it is public.
- Works from 320 px to wide screens, upright and sideways, in light and dark.

## Check
`python site/smoke.py` (needs `playwright` with Chromium). It uses contract rows, not the live system, and fails on console errors,
on a page that is too wide and on any call the contract does not name.
