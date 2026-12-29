# The website: what works, what is open

The newest fact wins: correct a line instead of adding one below it.

## Works
- 29 Dec, `site/smoke.py`: a named editorial channel shows beside the source credit when the catalogue gives both.
- 25 Dec, `site/smoke.py`: search through the server, best match first; the age question before anything 18+, also for a shared link; a Report button on
  every sticker and pack; source credit; contrast; five screen sizes; an iPhone gets no Android file.
- 25 Dec, on the live page: every link and all 444 sticker files answered.

## Open
- **No address for takedown requests** (owner). `TAKEDOWN_EMAIL` in `site/contact.js` is empty, so every page only points to the Report button.
- **Read `site/privacy.html` and `site/terms.html`** (owner): they were rewritten on 24 Dec for accounts, sync and backup. They and `support.html`
  still say to report "in the app"; the website has its own Report button now. May the text say so?
- **`site/terms.html` was not really rewritten on 24 Dec** (it still says "Last updated 4 December 2026" and "we don't upload them, and we can't see
  them"), so it now contradicts the new `site/privacy.html` about accounts, sync and backup. `terms.html:40` also says the vault "never leaves the
  device", but a backup file can carry it.
- The pages promise "New ones every day" / "Fresh daily" (`index.html`, `about.html`), but a pack goes public only once a theme has 12 stickers; and
  they promise adding to a cloned WhatsApp, which is paused and never tried on a phone. Long dashes and "checked for quality" break the word rules.
- Every page loads its fonts from Google; `site/privacy.html` does not mention it.
- A page to ask for an account and its data to be deleted. Google Play wants one once the app has accounts.
- Nobody has yet tapped "Open in the app" on a phone and seen the app open.
- Not built: a page per pack that search engines can find, a sitemap, a sign-up for testers.
- **When this repository takes over:** links people already shared point to the old address, so the old page stays and sends them on.
