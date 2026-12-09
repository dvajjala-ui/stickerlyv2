# Sticker.ly reference pull: a local database of their packs, to study grouping

**Status (9 Dec 2026):** decided by the owner ("Phone + pack pages"), then paused the same day: "don't start
implementing, the phone is not connected". This page holds the research and the procedure, so the pull is a
90-minute job on the day the phone is here. Nothing from Sticker.ly enters the repo, a build, the catalogue or any
model; the database lives in `work/` (git-ignored). Findings go in section 7 once the pull has run.

Companions: [competitor-teardown.md](competitor-teardown.md) (APK, backend hosts, provider contract),
[stickerly-apk-ui-review.md](stickerly-apk-ui-review.md) (Room tables, deep links, share links) and
[stickerly-live-tour.md](stickerly-live-tour.md) (what the running app shows, measured on the S24).
**Copy structure and patterns only:** their art, names, logo and copy stay theirs.

## 1. Problem

Our packs are built by rules (TODO point 1: theme, feeling, category; public at 12, full at 15). The owner wants to
see how the category leader actually groups stickers: what a pack is there, how big, how it is named, who makes it,
what sits next to it, which facets its search offers, and what a single sticker carries. Not generic advice: real
packs in a database we can query, next to our own worker output.

## 2. What each source gives (checked 9 Dec 2026)

| Source | Reachable? | Gives | Does not give |
|---|---|---|---|
| Sticker.ly's own database on the phone (Room `packs`: name, authorName, isAnimated, isPrivate, resourceZip…; `stickers`: tags, isLiked) | **No.** Private app storage; the S24 is not rooted; `adb backup` skips app data for apps targeting Android 12+ | — | everything |
| Its sticker `ContentProvider` (`metadata`, `stickers/<id>`, `stickers_asset/…`) | **No** for adb. Exported behind `readPermission com.whatsapp.sticker.READ`, which the shell user does not hold (TODO point 4 found the same) | — | — |
| `/sdcard/Pictures/sticker.ly/` | **Yes**, read-only `adb pull` | stickers the owner saved to the gallery; PLUS saves are clean 512 px PNGs (live tour 1) | pack membership, names, tags |
| `/sdcard/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers/` | **Yes** | stickers that went through a chat (TODO point 4) | pack membership |
| `/sdcard/Android/data/com.snowcorp.stickerly.android/` | **Unknown** until the phone is attached: One UI may refuse the shell user on Android 11+ | possibly downloaded pack zips (`resourceZip`) | names, tags |
| **Screen walk** of the app (`uiautomator dump` after each deep link; owner present) | **Yes** | pack names, makers, pack codes, the meta line (`14.6K views • 4.5K downloads • CODE`), sticker counts on profile and collection rows, Home tabs and category circles, "Recommended For You" neighbours, Smart Search facets (13 languages; All/Regular/Animated; sort; minimum stickers), collections, History | images (screencap only), tags, emoji per sticker |
| **Public pack page** `https://sticker.ly/s/<code>`, no login | **Yes** | pack name, maker username, **9 preview stickers** (PNG and WebP on the CDN), the tray as `og:image`, and **5 related packs** ("TOP STICKERS": code, name, maker, 5 thumbnails each) | the rest of the pack (up to 30), tags, counts, categories, language, emoji per sticker, the animated flag (a WebP header check can stand in) |
| `GET https://api.sticker.ly/v3.1/status/overview?size=N` (the one open call theabbie's repo uses) | Reachable without a key, but **empty** (`contents: []`): it is the Status (video) feed, not packs | — | — |

Measured on three pages (`WTKQOQ`, `1MZJET`, `YOV168`; 23 to 24 KB each): every page lists exactly 9 of its own
stickers and 5 related packs with 5 thumbnails each. The CDN path is
`https://stickerly.pstatic.net/sticker_pack/<ownerId>/<code>/<resourceVersion>/<file>.png` (and `.webp`), which
matches the Room columns `resourceUrlPrefix`, `resourceVersion` and `resourceFiles` from the APK review. The page is
server-rendered (jQuery, slick, Adjust deep links `ahx4.adj.st/pack/<code>`); there is no in-page API call to mine.

So the phone gives fragments, the pack pages give the pack graph with a preview of each pack, and the app's screens
give the counts, facets and sections. The grouping study needs all three.

## 3. Terms, for the record

`https://sticker.ly/terms-of-use` (read 9 Dec; TODO point 4 said it could not be read earlier): User Content is
licensed "solely for your personal, non-commercial use"; "You may not copy, redistribute, transmit … or otherwise
make available any rights to the User Content, other than your own User Content". No clause names crawling or
automated access as such. The owner accepts the risk for a private, local, never-published reference set, as for
Pinterest (AGENTS.md, 2026-12-03). The rules that follow:

- nothing pulled is published, shipped in a build, put in the catalogue, used to train or prompt a model, or committed;
- `work/stickerly-ref/` is the only home; `work/` is already in `.gitignore`;
- the crawl is small (hundreds of pages, not tens of thousands), one request every two seconds, a plain user agent,
  and it stops on 429 or 403;
- Sticker.ly's names, logo, art and copy are never reproduced in our docs beyond pack codes and counts.

## 4. Where the data lives: `work/stickerly-ref/stickerly.sqlite`

SQLite, one file, plus `files/<code>/<file>` for the preview stickers and `phone/<folder>/<file>` for the pulls.

| Table | Columns (text unless said) | Filled by |
|---|---|---|
| `packs` | `code` PK, `name`, `maker`, `owner_id`, `resource_version` int, `tray_file`, `views` int, `downloads` int, `sticker_count` int, `is_animated` int, `is_paid` int, `language`, `first_seen_on` (page / app / phone), `page_fetched_at`, `app_seen_at` | pages, walk |
| `stickers` | `pack_code`, `file`, `ext`, `position` int, `sha256`, `bytes` int, `width` int, `height` int, `animated` int (WebP header), `emojis` (JSON, from the app where seen), `source` | pages, phone |
| `related` | `from_code`, `to_code`, `position` int, `seen_on` (page / app), `seen_at` | pages ("TOP STICKERS"), walk ("Recommended For You") |
| `app_screens` | `screen` (home-foryou / trending / search / pack / profile / collection / history), `query`, `position` int, `pack_code`, `label`, `text`, `seen_at` | walk |
| `search_facets` | `kind` (language / type / sort / search_by / min_stickers), `value` | walk |
| `phone_files` | `path`, `sha256`, `bytes` int, `width` int, `height` int, `matched_pack_code` | pulls |
| `fetch_log` | `url`, `status` int, `bytes` int, `fetched_at` | pages |

Queries this should answer: pack size distribution (from profile and collection rows, since the pack page never
shows a count); how names are written (language, emoji, numbering like "#2" or "(2)"); maker concentration (packs
per maker; verified makers); how tight the related-pack graph is (do neighbours share a maker, a language, a
subject); the language mix of what Indian searches return; the animated share; which facets their search exposes
that ours does not.

## 5. Procedure, on the day the phone is here (about 90 minutes, owner present)

**0. Toolchain.** `D:\dev` is often absent; a working adb is at
`F:\dwarkesh\.stickerdock-toolchain\android-sdk\platform-tools\adb.exe`. `tools/device-facts.sh` and
`tools/droid.py` both honour `$ADB`. Check that `adb get-state` says `device`. Python: `C:\Python314\python.exe -I`.

**1. Phone, read-only (10 min).** `adb pull` the three folders of section 2 into `work/stickerly-ref/phone/`;
`ls -la` the `Android/data` folder and record whether the shell may read it; hash every file into `phone_files`.
No file on the phone is touched, moved or deleted. The one watermarked test save from the first tour
(`Pictures/sticker.ly/-1657679931.png`) is still the owner's to delete.

**2. Screen walk (40 min).** Open screens by deep link (`adb shell am start -a android.intent.action.VIEW -d
"stickerly://…"`, from the APK review's table) and read each with `python tools/droid.py texts`, scrolling with
`input swipe`, three screens deep:

- `home?tab=foryou`, `home?tab=trending`, `home?tab=following`, `home?tab=artists`: tab names, category circles and
  their OR queries, the first 30 pack rows (name, maker, age, downloads).
- `search?keyword=<q>` for the seed queries (section 8), Packs and Stickers tabs: rows with name, maker, counts; the
  Smart Search sheet's facets, opened and closed without applying.
- `pack/<code>` for every code seen: the meta line, the maker card (name, verified, followers), the grid (count the
  cells; note the crown position), "Last Updated", the first 10 "Recommended For You" rows.
- `my?tab=public`, `history`: the owner's own packs and the backed-up ones, with their Share pills.

Never tap: Add or Add to WhatsApp, like, follow, report, block, hide, PLUS or any purchase, any ad, share targets,
settings or account, save, download or publish in the editor. Delete our own entries from Recent Searches at the end.
The live tour's rules and side-effect notes apply as written.

**3. Pack pages (20 min, unattended).** Seeds: every code from step 2. Fetch `/s/<code>`, parse the title, maker,
9 preview files and 5 related codes; follow related codes two hops (a seed yields at most 1 + 5 + 25 pages); cap the
whole crawl at 300 pages and the preview downloads at 2,700 files (about 50 MB). One request every two seconds.

**4. Cross-match (5 min).** Exact `sha256` matches between phone files and preview files will be rare (gallery
saves are re-encoded PNGs); record both and, if useful, reuse the worker's perceptual hash from
[deduplication.md](deduplication.md).

**5. Findings (15 min).** Run the queries of section 4 and write the numbers into section 7 below, with the date.

A small script `tools/stickerly_ref.py` (stdlib only: `sqlite3`, `urllib`, `html.parser`, the `droid.py` helpers)
does steps 1, 3 and 4; step 2 stays interactive. It is **not written yet**, on the owner's instruction of 9 Dec.

## 6. What this cannot answer, and the fallback

- **Whole packs.** Stickers 10 to 30 of a pack exist only in the app's grid (80 dp tiles, about 150 px on screencap)
  or in WhatsApp after Add, which we never tap. The 9-sticker preview is accepted as the sample.
- **Tags.** Not shown on any screen or page; the APK keeps `tags` per sticker and search matches them. Fallback:
  search tag-like words and record which packs come back (`app_screens` with the query).
- **Why a pack is recommended.** Only the neighbours are visible, not the rule. The graph itself is the evidence.
- **Discover feed order.** The For you feed is personalised to the owner's account; Trending is the neutral view.

## 7. Findings

Empty until the pull has run.

## 8. Open questions for the owner

1. Seed queries for the search walk. Proposed: hindi, tamil, telugu, cricket, bollywood, office, savage, love, good
   morning, birthday, plus the five category circles.
2. The crawl cap: 300 pages and two hops, or less.
3. Whether the owner's own four exported packs (TODO point 4) are seeds too.
