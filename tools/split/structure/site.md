# Structure of the website

A few static pages. No build step, no server, no cookies for tracking.

## Where things are
| File | What it does |
|---|---|
| `site/index.html` | The shop window: packs and stickers, search, topics, a pack's own page. Its code is in the page |
| `site/about.html`, `support.html`, `privacy.html`, `terms.html` | Text pages, styled by `page.css` |
| `site/contact.js` | The address for takedown requests, for the privacy, terms and support pages. Empty today |
| `site/icon.svg`, `og.png`, `manifest.webmanifest` | Icon, the picture shown when a link is shared, install details |
| `site/vercel.json` | Security headers, if it is hosted on Vercel |
| `site/smoke.py` | The test, in a real browser |
| `docs/status/site.md` | What works and what is open |
| `contracts/` | What the page may read, with sample rows |

## How the page works (`index.html`)
1. `load()` reads packs or stickers with the public key; `render()` draws them; `renderCats()` draws the topics that have content.
2. `search()` asks the server (`search_packs`, `search_stickers_v2`). Without an answer the page searches what it has.
3. `openPack()` shows one pack. `packLink()` makes its address, `?pack=<id>`, and `syncFromUrl()` opens it from a shared link.
4. An opened pack offers "Open in StickerDock" (`stickerdock://pack/<id>`) and, not on an iPhone, "Get the app" (`APK_URL`).
5. The Report button on every sticker and pack asks for a reason and calls `report_content`.
6. Nothing 18+ is drawn before the visitor says "18 or older" (`setAdult()`), also from a shared link. That choice, the tab and
   light or dark are kept in the visitor's own browser, nowhere else.
7. `emptyState()` and `errorState()` cover no results and no connection.

## Settings
None. The public address and key are in `index.html`. `APK_URL` is where the Android file is.

## Builds on GitHub
| File | When | Result |
|---|---|---|
| `site.yml` | Every change to the code | Runs `smoke.py` |
| `pages.yml` | Every change to `main`, once `LIVE` is `on` | Publishes to GitHub Pages (free only for a public repository) |

To look at it here: start `site` from `.claude/launch.json` (needs Node), or serve the `site` folder with any file server.
