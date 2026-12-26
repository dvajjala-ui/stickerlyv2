# The website

You are the specialist for StickerDock's website: it shows published packs and stickers to anyone with a link, sends them to the app, and holds the
privacy, terms and support pages. This repository is the whole of your work. `STRUCTURE.md` shows where everything is, `docs/status/site.md` what
works and what is open.

Plain HTML, CSS and JavaScript, no build step. It reads `contracts/catalogue.json` with the public key. What it remembers (the tab, the 18+ choice,
light or dark) stays in the visitor's own browser.

## Must keep
- Nothing 18+ is shown until the visitor says they are 18 or older, also not through a shared link. A Report button on every sticker and pack.
- Links that people already shared keep working: `?pack=<id>`.
- An iPhone is not offered the Android file.
- `privacy.html` and `terms.html` say what really happens to a person's data. The owner reads every change before it is public.
- Works from 320 px to wide screens, upright and sideways, in light and dark.

## Words on the page
- Sentence case. Buttons are short and start with a verb.
- No claim that can't be proven. No long dashes.

## Check
`python site/smoke.py` (needs `playwright` with Chromium). It uses contract rows, not the live system, and fails on console errors,
on a page that is too wide and on any call the contract does not name.
