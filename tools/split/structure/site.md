# Structure of the website

A few static pages. No build step, no server, no cookies for tracking.

## Where things are
| File | What it does |
|---|---|
| `site/index.html` | The shop window: packs and stickers, search, topics, a pack's own page. Its code is in the page |
| `site/about.html`, `support.html`, `privacy.html`, `terms.html` | Text pages, styled by `page.css` |
| `site/contact.js` | The one contact address, used everywhere |
| `site/icon.svg`, `og.png`, `manifest.webmanifest` | Icon, the picture shown when a link is shared, install details |
| `site/vercel.json` | Security headers, if it is hosted on Vercel |
| `site/smoke.py` | The test, in a real browser |
| `contracts/` | What the page may read, with sample rows |

## How the page works (`index.html`)
1. `load()` reads packs or stickers with the public key; `render()` draws them; `renderCats()` draws the topics that have content.
2. `openPack()` shows one pack. `packLink()` makes its address, `?pack=<id>`, and `syncFromUrl()` opens it from a shared link.
3. "Get the app" opens the app if it is there, or offers `APK_URL`. An iPhone gets a different text (`IPHONE`).
4. The tab and the 18+ choice are kept in the visitor's own browser, nowhere else.
5. `emptyState()` and `errorState()` cover no results and no connection.

## Settings
None. The public address and key are in `index.html`. `APK_URL` is where the Android file is.

## Builds on GitHub
| File | When | Result |
|---|---|---|
| `site.yml` | Every change to the code | Runs `smoke.py` |
| `pages.yml` | Every change to `main`, once `LIVE` is `on` | Publishes to GitHub Pages (free only for a public repository) |

To look at it here: start `site` from `.claude/launch.json` (needs Node), or serve the `site` folder with any file server.
