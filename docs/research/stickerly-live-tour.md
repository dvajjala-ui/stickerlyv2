# Sticker.ly live tour: measured UI, feature gaps and build plan

This page adds to [stickerly-apk-ui-review.md](stickerly-apk-ui-review.md), a static read of the APK, and
[competitor-teardown.md](competitor-teardown.md), which covers architecture, monetisation and the WhatsApp contract. It
records what the running app does on a real phone, corrects the APK review's inferred values, and turns the gaps into a
build plan for StickerDock.

**Copy structure and patterns only.** Sticker.ly's name, logo, art, illustrations, icons, palette and copy are theirs.
Nothing from the app is copied into this repo, and every plan item below uses our own tokens (`Theme.kt`), our own icons
and our own words.

## 1. Method

- **When and what.** 4 Dec 2026, Sticker.ly **3.29.0** (versionCode 1032900, the same build the APK review read), on the
  owner's Galaxy S24 Ultra over USB debugging. The owner was present and asked for the tour. The app was used as it was
  already signed in on the phone. PLUS was already active on that account, so the paywall could not be opened (see 2.14).
- **Screen.** The phone runs 720 × 1560 px at density 300. That makes 1 dp = 1.875 px and the screen **384 × 832 dp**.
  The APK review assumed 412 dp, but at the phone's current display size it is 384 dp, and every number on this page is
  at 384 dp. Width-weighted items, such as the home row thumbnails, grow on wider screens. Fixed items, such as grid
  cells and pills, stay the same size.
- **How values were measured.**
  - View-system and most Compose bounds come from `uiautomator dump`, converted from px to dp. These are within about
    ±0.5 dp.
  - Compose surfaces without semantics (row thumbnails, the editor canvas) were measured on `screencap` PNGs with
    Pillow. These are within about ±1 dp.
  - Colours and gaps were checked by sampling pixels. Text sizes come from line boxes and glyph height, within about
    ±1 dp, so "15 dp text" means roughly 15 sp.
  - Behaviour was tested with taps, swipes, long-presses and Back via `adb input`. The foreground app was checked
    before every batch of taps.
- **What I did not touch.** I did not tap:
  - Add or Add to WhatsApp, like, follow, report, block or comment;
  - any purchase, PLUS or paywall button, or any ad;
  - share targets;
  - account or settings changes;
  - save or publish in the editor.

  I did not browse personal photos. In the picker, only the test image `sd_test_1.png` was used.
- **Side effects, for the owner.**
  1. The download icon in the sticker viewer showed a full-screen interstitial ad before saving. I closed the ad with
     its own X, and the app then saved the sticker as a watermarked 512 × 512 PNG at
     `/sdcard/Pictures/sticker.ly/-1657679931.png`. I left the file in place for the owner to delete.
  2. My test searches were added to the app's recent-search list. I removed them. The remaining "meme" entry may also
     be mine.
  3. A test caption was added in the editor. I discarded it through the app's own discard dialog. Nothing was saved,
     uploaded or published.
- **Where the evidence is.** Screenshots and dumps are kept only in the session scratchpad, not in the repo.
- **Marks.** *(not verified)* means I saw something but did not exercise it, or could not measure it.

## 2. Screen by screen

### 2.0 Corrections to the APK review

| Item | APK review said | Measured live (384 dp) | Verdict |
|---|---|---|---|
| Screen width | "S24's 412 dp" | 384 dp at the phone's current display size | Corrected |
| Home tabs | For you · Trending · Following · Creator · Status · Sticker | Only 4: **For you · Creator · Trending · Following** | Corrected for this build and account. The server may gate tabs *(not verified)* |
| Home and For you pack row | 139 dp; 5 thumbnails at 58 dp; 30 dp pill | Row 140.8 dp (the first row is 147 dp). Thumbnails are **width-weighted**: 62.6 dp at 384 dp with about 9.6 dp gaps. Pill is 62 × 29 dp visible, with a **62 × 48 dp hit area** | Height confirmed. Thumbnails are weighted, not fixed |
| "Recommended For You" rows (pack page) | (same row) | Row 139.2 dp, thumbnails **fixed 58.1 dp** at a 73 dp pitch, pill 64 × 28–30 dp | 58 dp confirmed for this list only |
| Pack detail grid | 90 dp target, 4 columns *(inferred)* | **3 columns** at a 128 dp pitch with an **80 dp image** and a 24 dp side inset. A 34 dp like hit area sits at each cell's top-right | Corrected |
| Our grid at that width | "`Adaptive(80.dp)` gives 5" | With our 16 dp padding and 8 dp spacing, it gives **4 columns of 82 dp (70 dp image)** | Corrected |
| Single-sticker grids | 2 columns; `#F9F9F9` tiles with 15 dp corners | Trending, Stickers search results and the pack grid are all **3 columns** at 128 dp with an 80 dp image. Related stickers use a 71.5 dp image. **No tile fill or frame**: the pixels between stickers are pure white | Corrected for these screens. Liked or GIF grids may still differ *(not verified)* |
| Export bar | Fixed 76 dp; full-width green pill and 74 dp round Share | Layout 76.3 dp; the visible pill is about 291 × 52 dp. Share is 48 dp visible, 74 dp with its shadow. The bar **floats over the list with no divider**, and the bottom nav stays visible | Confirmed, with visible sizes |
| Tab bar | 5 × 20%; 50 dp row; 34 dp icons; 10 dp labels; 1 dp divider | 5 × 76.8 dp; 50.1 dp row; 34.1 dp icons; a 16 dp label line (glyphs about 10 dp); 1 dp divider | Confirmed |
| Sheets | 20 dp top corners, 40 × 4 handle, 56 dp rows | Share and Sort sheets: 20 dp corners, 40 × 4 handle, Sort rows 40 dp. The pack ⋮ sheet is square-cornered with 56 dp rows | Partly confirmed |
| Sticker detail | White card; 34 dp icons; 50 dp export; related in 3 columns | A **full page**, not a sheet. Sticker 176 dp on a 196 dp band, three 34 dp icons at a 70 dp pitch, a 352 × 50 dp button, related stickers in 3 columns | Confirmed |
| Saves | Watermarked for free users | The saved PNG has the watermark, **and an interstitial ad runs before the save** | Confirmed, plus the ad gate |

### 2.1 Global chrome and navigation
- **Bottom bar.** Five equal 76.8 dp cells: Home, Search, Create, Fonts and Profile.
  - The touch row is 50 dp: a 34 dp icon over a 16 dp label line, with a 1 dp light-grey divider above.
  - The selected tab shows a filled glyph. Create is a filled circle with a plus. Profile shows the user's avatar.
  - On the Create tab, the whole bar turns dark.
- **Back stacks.** Each tab keeps its own back stack. A pack opened from Search is still open after a trip to Home.
- **Reselecting a tab.**
  - On an inner screen, it pops back to the tab's root.
  - On Home at its root, it scrolls to the top and reloads, with a small centred spinner and no skeleton.
  - Pull to refresh was not seen on Home. The sticker page has a refresh container *(not exercised)*.
- **Status bar.** It sits over a 34 dp white overlay, and content starts below it.
- **Why it feels good.** You never lose your place. Each tab is its own "room", and one gesture (tapping the tab again)
  always gets you home.

### 2.2 Home: header and For you
- **Header.**
  - A tinted band holds a 48.5 dp app bar: a 119 × 34 dp logo, a PLUS badge, and a menu icon that opens Settings.
  - Below it is the search field. Its slot is 56 dp, the field is 54.4 dp (about 48 dp visible), it is about 350 dp
    wide with an 8 dp radius and a coloured stroke, and it has a brand mark at the left and a search glyph at the right.
- **Tabs.** A white sheet with 20 dp top corners carries a **44.8 dp tab strip** with four tabs: For you, Creator,
  Trending and Following.
  - The text tabs are 70–85 dp wide, and the indicator is 2 dp, dark, at text width.
  - The tabs are a ViewPager, so a horizontal swipe changes tab. A swipe on the category row also changes tab.
- **Collapse on scroll.** The logo row collapses. The search field and tab strip **pin** at the top, and the header
  turns white. In the pinned state, the field starts at y = 34 and the tabs at y = 90; the feed starts at 135 dp.
- **For you, top section.**
  - **Category circles.** A row of five circles that does not scroll: a 65 dp image in a 70 dp cell with a 16 dp label.
    Tapping one opens Search with a **multilingual OR query**, written like `christmas | navidad | natal | santa`.
  - **Promo banner.** A full-bleed 96 dp promo banner carousel with a small "1/1" counter pill.
- **The feed.** An endless list of identical pack rows, with no section headers in about 40 rows.
  - About one row in five is a paid pack, marked with a crown pill in place of the download count.
  - The content leans heavily to Indonesian, Brazilian and Latin American packs, with little Indian content.
- **Pack row** (measured on 4 rows):
  - The row is 140.8 dp with a 16 dp side inset.
  - The title is 15 dp text on a 17.6 dp line, starting 12 dp from the row top. The **age** follows 8 dp after it in
    lighter 11 dp text: `16h`, `7d`, `2w`, `6mo`, `1y`.
  - The meta line is `author • 1.7K downloads` in 11 dp grey (12.8 dp line), 20 dp below the title.
  - The **Add pill** sits at the top-right, aligned with the title. It is 62 × 29 dp visible with a 48 dp-tall hit area,
    has a pale fill, and holds a WhatsApp glyph and "Add".
  - **Five thumbnails** are width-weighted at 62.6 dp with about 9.6 dp gaps. They are square, have no tile background,
    corner radius or frame, are contain-fit, and **animate in place**. They start about 54 dp below the row top and
    leave about 24 dp below.
  - There is no "animated" badge, because the motion is the badge. Stickers with sound get a small muted-speaker icon in
    a translucent circle at the top-left.
  - A tap or long-press anywhere on the row, thumbnails included, opens the pack.
- **Number formats.** Counts are compact: `792`, `1.1K`, `39.2K`, `506.2K`. A trailing `.0` is dropped (`370K`,
  `112K`), except in follower counts, which keep it (`153.0K Followers`).
- **Coach marks.** A coach-mark layer (`composeCoachMarkView`, 100 dp) sits above the bottom bar. Its content was not
  seen *(not verified)*.
- **Why it feels good.**
  - Every row has the same rhythm, so the eye can scan.
  - Five large moving stickers per row show what a pack *is* before any tap.
  - The age and download count give quick social proof.
  - The one action is quiet (a grey pill), so twenty rows never shout.
  - The sticker art is the only colour on the page.

### 2.3 Creator tab
- The same banner carousel opens the tab (here a creator programme promo, 1/2).
- **Creator cards** are 343.5 dp wide with 20 dp margins and a soft shadow:
  - a 98 dp cover;
  - an 80 dp avatar inside an 88 dp white ring, overlapping the cover;
  - a name on a 26 dp line with a verified mark, and the follower count;
  - a 2-line centred bio;
  - five 54 dp sticker previews;
  - a 144 × 40 dp Follow pill.
- **Why it works.** It makes people the unit of discovery. We have no accounts in this release (`docs/PRODUCT.md`), so
  the takeaway is the card *shape*, which could be used for a source or collection, not the follow mechanic.

### 2.4 Trending tab
- A 3-column grid of single stickers: 128 dp cells, an 80 dp image, and an outline heart (34 dp hit area) at the
  top-right of each cell. There are no frames.
- **Why it works.** It is a fast "what's hot" scan with big tap targets.

### 2.5 Following tab
- With nothing followed, the tab shows one line of plain text and nothing else: no illustration and no call to action.
  This is a weak spot.

### 2.6 Search
- **Field.** A focused field with a clear × and a Cancel text button. There are **no as-you-type suggestions**.
- **Empty state.**
  - "Recent Searches" shows removable grey chips in a horizontal scroll, with a "Delete All" link.
  - "Suggested For You" was **blank**: a header with nothing under it and no fallback.
- **Results.** Results come in three tabs: Packs, Stickers and Accounts. The last tab used is remembered.
  - **Packs tab.** A pale filter band scrolls away with the results. It holds:
    - an "Expanded Result" toggle;
    - a purple paid "Filter" button;
    - chips for Sort, Language, Stickers, Search by and Type (white pills about 33 dp tall, with a 2 dp light stroke and
      a chevron).

    Under the band, the results use the same pack rows as Home.
  - **Stickers tab.** The same 3-column 128 dp grid.
  - **Accounts tab.** Rows with a 56 dp avatar, a name and a handle.
- **Filter screen** (full screen with an X):
  - an "expanded results" switch that lifts the 100-result cap;
  - **Sort**, a bottom sheet with Recommended, Most Recent, Most Popular and Most Relevant (40 dp rows, check mark on the
    current one);
  - **Language** flag chips: All, plus about 13 languages including Hindi;
  - a **minimum-stickers slider** (5–30);
  - **Search by**: all, pack name or creator name;
  - **Sticker type**: all, regular or animated;
  - a 50 dp Apply button.
- **Matching is lexical.** `chai` returned prefix matches such as "chainsaw" and a person's name, plus one Tamil pack.
  There is no sign of semantic or Hinglish-aware matching.
- **Pack codes.** Searching a 6-character code (`WTKQOQ`) puts a grey rounded card at the top, labelled "Pack code:"
  with the code and 6 small thumbnails and a chevron. The normal results follow below it.
- **Why it feels good.** Recent searches make repeat visits one tap, and the code card makes sharing by code reliable.
  **Weak spots:** the blank suggestions area and the literal matching.

### 2.7 Pack page
- **App bar** (56 dp): back, a heart (like) and ⋮. Once the header scrolls away, the **pack name moves into the app
  bar**.
- **Header.**
  - The title is 22 dp text on a 30 dp line, with a 20 dp inset.
  - The meta line reads `14.6K views • 4.5K downloads • WTKQOQ ⧉`. The pack code is 6 alphanumerics with a 14 dp copy
    icon.
  - The creator card is a pale fill with about an 8 dp radius, 352 × 62 dp. It holds a 36 dp avatar, a name with a
    verified mark, the follower count, and a 61 × 28 dp Follow pill.
- **Grid.**
  - It is 3 columns at a 128 dp pitch with 80 dp images on pure white, and a heart at each cell's top-right.
  - A small crown under the first sticker marks the tray icon.
  - **No sticker count is shown anywhere.**
- **End of the page.**
  - A grey "Last Updated" line with a full date.
  - A "Recommended For You" header.
  - An **endless list of related pack rows**: 139.2 dp each, with fixed 58 dp thumbnails.
- **Export bar.** It floats over the content with no divider. It has a green pill about 291 × 52 dp ("Add to WhatsApp"
  with a glyph) and a white round Share button (48 dp, 74 dp with its shadow). The bottom nav stays visible below it.
- **Opening.**
  - The header text appears **instantly** from the list data.
  - The grid is **blank** (hearts only, no placeholders) until the images load.
  - Long-press on a row opens the same page.
- **⋮ sheet.** Square-cornered, with 56 dp rows and icons: See pack info, Hide, and Report (in red).
- **Pack info.** A full screen with an X. It shows a 185 dp tray image and four fields with copy icons and 0.5 dp
  underlines: pack name, creator, pack link (`https://sticker.ly/s/<code>`) and pack code.
- **Share sheet** (303 dp, 20 dp corners, 40 × 4 handle):
  - "Add to" with a full-width 352 × 50 dp WhatsApp pill. Telegram appears only when it is installed *(inferred
    from the APK; not installed here)*.
  - "Share": a horizontal scroll of 58 dp grey circles at an 87 dp pitch: Copy code, Copy link, WhatsApp, Snapchat,
    Twitter and More.
- **Why it feels good.**
  - The page is a destination with a big title, social proof, a short code you can read aloud, and an airy grid of
    unframed stickers.
  - The one green action is always reachable.
  - The page **never dead-ends**, because related packs keep going.
  - **Weak spots:** the blank grid while loading, no sticker count, and like and follow are the only ways to keep
    something.

### 2.8 Sticker page
- **What it is.** A full page, not a sheet, opened by tap or long-press on any sticker. You cannot swipe sideways to
  the next sticker.
- **App bar.** Back, the author's avatar and name, "• Follow" in accent text, and ⋮ (Share, Hide, Report).
- **Sticker.** 176 dp on a 196 dp band. Below it, `👁 157 • See More ›`: the view count, then a link to the pack.
- **Actions.** Three 34 dp icons at a 70 dp pitch: Like, Download and Add to collection. Under them, a full-width
  352 × 50 dp "Add to WhatsApp".
- **Download** means save to the gallery. It runs **behind an interstitial ad**, then shows a centred dark "Saved" toast
  and writes a **watermarked** 512 × 512 PNG.
- **"Related stickers"** (24.5 dp header) show in 3 columns of 128 dp cells with a 71.5 dp image and a 22 dp heart.
  The related picks looked unrelated in topic.
- **Why it works.** It is one big sticker, one primary action, and more below. **Weak spots:** the ad gate, the
  watermark, weak relatedness, and no swipe between stickers.

### 2.9 Create tab
- **The tab.** A full dark tab. It opens with "Create sticker" and two 170 × 76 dp tiles, Regular and Animated.
- **Template rails.** About 33 horizontal rails follow, each with an emoji title, 99 dp tiles and about 11 dp gaps.
  The topics are text styles, emotions, memes, animals, food, love, reactions and seasonal greetings.
- **Picker** (dark sheet):
  - an X and an album dropdown;
  - a green **"AI Cut" toggle that is on by default**;
  - a 3-column grid of 126 dp cells with 2 dp gaps;
  - a floating "Select" button for picking several images;
  - bottom tabs for Library and GIF.
- **GIF and Animated pickers.**
  - The GIF tab (a third-party GIF search) showed a connection error even though the network worked.
  - The Animated picker lists recent videos with duration labels, and has no AI Cut toggle.
- **No photo picked.** Closing the picker without picking leaves a blank canvas, so text-only stickers are possible.

### 2.10 Editor (Regular)
1. **Cut.**
   - The AI cut is applied **instantly** (under 1 s; it looks on-device *(not verified)*). It shows as a tinted mask
     over a dark grey canvas.
   - The top bar has back, undo, redo and an accent "Next".
   - The tool grid offers AI Cut, Rectangle, Lasso, Full, Brush and Erase. The selected tool gets a rounded grey
     highlight. No brush-size slider was visible.
2. **Templates.**
   - An outlined "Create without template" button sits above the rails.
   - Every template rail renders **the user's own cutout in that style**: personalised previews, with "More ›" on each
     rail. Some tiles are paid.
3. **Decorate.**
   - The canvas is square on a checkerboard, and the cutout gets an **automatic white outline**.
   - A coach pill explains long-press editing.
   - The top bar has an X, a "‹ Templates" pill, a download icon and an accent "Save".
   - The tools are Add, Text, Emoji, Sticker, GIF Sticker and Background.
     - **Text:** the canvas dims and a field appears with Done. It has fill and outline toggles, alignment, font chips
       (several paid) and colour swatches (some gradients paid).
     - **Background:** a sheet with gallery, transparent, gradients, solids and a third-party animated-backgrounds grid
       in 2 columns.
     - **Sticker:** category tabs (seasonal first) over a 5-column grid, with Cancel and Apply.
   - On exit, a dialog offers Cancel or Discard. I chose discard.
- **Why it feels good.**
  - You see a result within a second of picking a photo.
  - Step 2 shows *your* subject in twenty looks, so choosing is fun and nothing has to be typed.
  - The white outline makes any cutout look like a sticker by default.

### 2.11 Fonts tab
- **What it is.** A text field over a list of Unicode-styled versions of what you type: white text on a light-grey
  card, about 40 dp tall with an 8 dp radius, each with an accent "Copy" pill. The characters are joined with
  zero-width non-joiners.
- **Value to us.** It is a separate product, for styled text, not stickers. It is low value for us.

### 2.12 Profile, notifications and settings
- **Profile.**
  - The cover is about 150 dp, with bell, share and ⋮ in dark translucent circles.
  - The avatar is 80 dp with a ring, overlapping the cover. Below it are a 120 × 36 dp outlined "Edit Profile" pill,
    the names, and follower and following counts.
  - Four icon tabs: packs, private, liked and history.
- **Empty states.** A title and a subtitle only, with no button.
- **Liked.** Liked items are grouped into collections, each shown as a 70 dp tile on a pale card with a count.
- **History.**
  - An "N packs backed up" banner, then month headers.
  - Pack rows each have an outlined Share pill.
- **Notifications.** Rows with a 40 dp icon, the message and a relative time.
- **Settings** (48 dp rows):
  - a banner when push is off;
  - Account, Notifications, Invite a friend, Privacy, Restore Purchase and the PLUS page;
  - social sign-in links;
  - About (policies, open-source licences, content rules) and FAQs;
  - Log out.

### 2.13 Things I did not see
- **Age gating.** No age gate or 18+ lane was seen *(not verified; there may be none)*.
- **Accessibility.** I made no screen-reader or font-scale checks.
- **Haptics.** These cannot be observed over adb.

### 2.14 Screens I could not reach
| Screen | Why |
|---|---|
| Paywall | PLUS is already active on the phone's account, so the PLUS badge opens nothing |
| Onboarding and first run | It would need clearing data or a reinstall, which is not allowed |
| Save sticker, create pack, upload | Not allowed by the tour rules |
| Video trim editor | There is no test video on the phone, and picking personal videos is not allowed |
| Like, collection save, follow, report, hide | Not allowed by the tour rules (menus were read only) |
| Add to WhatsApp, and how it handles several WhatsApps | Not allowed by the tour rules |
| Status and Sticker home tabs | Not present in this build or account |
| Copy-code toast | I did not tap copy |
| Third-party GIF search | It showed a connection error while the network worked |
| "Suggested For You" | It was blank |
| About Content page | Not opened |

## 3. Feature inventory

"Ours" uses yes, partial or no, and names the file. Paths are under `app/shared/src/commonMain/kotlin/app/stickerdock/`
unless they start with `app/androidApp` or `backend/`.

| Feature | Where in Sticker.ly | How it works there | Ours |
|---|---|---|---|
| Bottom bar with centre Create | Everywhere | 5 × 76.8 dp, 34 dp icons; Create is its own tab | **Yes**: `ui/Brand.kt` `DockBar` (4 tabs and a raised Create opening `CreateSheet`) |
| Per-tab back stacks; reselect pops, scrolls up and reloads | Everywhere | Each tab is its own stack | **No**: `ui/Root.kt` has one NavHost, and Pack is a global route |
| Collapsing header with pinned search and tabs | Home | The logo row collapses; search and tabs stay | **No**: `ui/ReactionHome.kt`, `ui/DiscoverScreen.kt` |
| Swipeable top tabs | Home | ViewPager across 4 feeds | **Partial**: Discover category chips (`DiscoverScreen.kt` `CATEGORIES`); no swipe |
| Category circles | For you | 5 fixed circles running OR-synonym searches | **Partial**: chips only (`CATEGORIES`, and `MOODS` in `ReactionHome.kt`) |
| Promo banner | Home, Creator | 96 dp carousel | **No** (and none needed for ads) |
| Pack row feed | Home, search, related | 141 dp rows; 5 animated thumbnails; age; downloads; Add pill | **Partial**: `RemotePackCard` in `ReactionHome.kt`. A card with 5 small framed thumbnails, no age, credit or count. On Discover it is a 280 dp carousel |
| Compact counts and relative age | Rows, pack page | `1.1K`, `370K`; `16h`, `6mo` | **No** |
| Sticker grid | Pack, Trending, search | 3 columns, 128 dp pitch, 80 dp image, no frames | **Partial**: `ui/Components.kt` `StickerTile`; 4 columns of 82 dp, framed cards |
| Like or heart on stickers | Grids, sticker page | Heart with a 34 dp hit area | **Partial**: ★ Saved (`StickerTile` badge, `LibraryScreen.kt` filter) |
| Collections | Sticker page, Profile | Add to collection | **Partial**: ★ Saved and user packs (`library/Library.kt`) |
| Follow creators; following feed | Creator, Following, pack page | Accounts | **No**, by design (no accounts this release) |
| Recent searches | Search | Removable chips and Delete All | **No**: `DiscoverScreen.kt` `SearchPill` |
| Search results by type | Search | Packs, Stickers and Accounts tabs | **Partial**: stickers only (`discover/DiscoverClient.kt` `search` → `search_stickers` RPC) |
| Search filters | Search | Sort, language, minimum stickers, name or creator, type | **No** |
| Search by pack code | Search | 6-character code card above results | **Partial**: pasting the full UUID code or a link opens the pack (`core/DeepLink.kt` `fromSearch`) |
| Fuzzy and Hinglish search | No (lexical) | — | **Yes**: trigram, full-text and substring over tagged `search_text` (`backend/supabase/migrations/20261105000001_core.sql`) |
| Pack page as a full screen | Pack | Header, credit card, grid, floating export | **Partial**: full screen for local packs (`ui/PackScreen.kt`). Discover packs open `PackPreviewSheet` (`DiscoverScreen.kt`) |
| Views and downloads on the pack | Pack meta | Counts | **No** (no counters in the backend) |
| Short pack code with copy | Pack meta, pack info, share | 6 alphanumerics | **Partial**: a UUID "pack code" in the `PackPreviewSheet` ⋮ |
| Collapsing title on the pack page | Pack | Title moves into the app bar | **No**: `PackScreen.kt` |
| Last updated | End of pack | A date | **No** (`RemotePack.updatedAt` exists) |
| Related packs | End of pack | Endless rows | **No** |
| Floating Add bar | Pack | Green pill and Share | **Yes, better**: `PackScreen.kt` `AddBar` with per-WhatsApp status, under-3 and over-30 states |
| Hide pack | Pack ⋮ | Hides from feeds *(not exercised)* | **No** |
| Report | Pack ⋮, sticker ⋮ | Report flow *(not exercised)* | **Yes**: `DiscoverScreen.kt` `ReportDialog` (6 reasons) and backend `report_content` |
| Share sheet | Pack | Add to WhatsApp or Telegram, copy code or link, apps | **Partial**: Share pack and `.wastickers` in the `PackScreen.kt` overflow |
| Sticker page | Any sticker | Full page; related stickers | **Partial**: sheets (`DiscoverScreen.kt`; `LibraryScreen.kt` `StickerSheet`); no related stickers |
| Save to gallery | Sticker page | Behind an ad, watermarked | **Yes, better**: no ad and no watermark (Save, and "Save all to gallery" in `PackScreen.kt`) |
| Create from photo or video | Create tab | Regular and Animated | **Yes**: `Root.kt` `CreateSheet` → `app/androidApp/.../create/CreateStickerActivity.kt`, `CreateVideoStickerActivity.kt` |
| Automatic AI cut | Picker and editor | On by default, under 1 s | **Partial**: ML Kit on device (`create/Cutout.kt`), but an opt-in switch |
| Cut tools | Editor step 1 | AI, rectangle, lasso, full, brush, erase, undo and redo | **Partial**: erase and bring-back brush with size, undo and reset (`create/TouchUp.kt`). No lasso, rectangle or redo |
| Personalised template previews | Editor step 2 | User's cutout in each style | **No** |
| Automatic white outline | Editor step 3 | On by default | **Yes**: `create/StickerComposer.kt` `CreateRecipe.outline = true` |
| Text layer | Editor step 3 | Fonts, colours, outline, alignment, free position | **Partial**: one caption style at top or bottom (`create/CaptionLayer.kt`) |
| Emoji, sticker and GIF layers; backgrounds | Editor step 3 | Layer sheets | **No** |
| Discard confirmation | Editor exit | Cancel or Discard | **No**: `CreateStickerActivity.kt` |
| Template rails as an entry point | Create tab | About 33 rails | **No** |
| Unicode font styler | Fonts tab | Copy styled text | **No** (low value) |
| Profile, private, liked, history | Profile | Account-backed | **Partial**: Library (`LibraryScreen.kt`) and file backup (`host/HostActions.kt` `exportBackup`); no accounts |
| Notifications | Profile | Activity list | **Partial**: "follow updates" for saved Discover packs (`DiscoverClient.refreshFollowed`) |
| Pull to refresh, inline errors, end of feed | Not seen on Home | — | **Yes**: `DiscoverScreen.kt` (`PullToRefreshBox`, `InlineError`, end footer) |
| Keyboard | Not seen | — | **Yes**: `ui/KeyboardPanel.kt` |
| Several WhatsApps | One generic button *(behaviour not verified)* | — | **Yes**: per-target status in `AddBar` and `ui/WhatsAppScreen.kt` |
| 18+ lane with gate and blur | Not seen | — | **Yes**: `AgeGateDialog`, and `blurred` thumbnails in `RemotePackCard` |
| Source credit and AI label | Creator identity only | — | **Yes**: credit and "AI-generated" in the Discover sticker sheet |

## 4. Honest comparison

### What they do better than us
1. **Discovery has no dead ends.**
   - Every surface ends in more: rows lead to the pack page, which leads to related packs, and the sticker page leads to
     related stickers.
   - Our Discover packs sit in a 280 dp horizontal carousel. There, `RemotePackCard` thumbnails come out at about 46 dp
     slots with **40 dp images**, against their 62.6 dp.
   - Our pack sheet and sticker sheet simply end.
2. **The pack row is better information design.**
   - Each row shows the age, the author and a count, then five big moving stickers with no frames.
   - Ours has a framed card, small framed thumbnails, and only "N stickers". The `Get` pill is volt, which is loud when
     repeated down a list.
3. **The pack page is a destination.**
   - It has a big title, social proof, a short code, a credit card, an airy 3-column grid, a floating action, an update
     date and related packs.
   - Discover packs on our side open as a bottom sheet with a 76 dp grid.
4. **Creating is faster and richer.**
   - The cutout is automatic in under a second, there are lasso and rectangle tools, the templates show *your* subject,
     and the finish step has text, emoji, sticker and background layers, plus a discard guard.
   - Ours is a single scrolling form: opt-in background removal, one caption style, and no discard guard.
5. **Navigation is better.** They have per-tab stacks, reselect-to-top, and a collapsing header with pinned search
   and tabs.
6. **Search is broader.** It returns packs as well as stickers, remembers recent searches, offers filters and has a
   code card.
7. **Sharing is better.** Their 6-character codes can be read aloud, and one sheet offers copy code, copy link and
   apps.
8. **The look is calm.** Stickers sit on pure white, without frames, so they read as stickers. Our tiles put every
   sticker on a card (`StickerTile`: surfaceContainerLowest, 14 dp radius, 6 dp inset).

### Where we are already better
1. **No ads and no watermark.** Their gallery save went through an interstitial ad and stamped a watermark. Ours saves
   clean, and our hard rules keep it that way.
2. **Every WhatsApp.** `AddBar` shows status for each target and handles packs under 3 or over 30. Theirs is one
   generic button.
3. **Keyboard.** We have a sticker keyboard. None was seen in their app.
4. **India and Hinglish.**
   - Their feed is mostly Indonesian and Latin American, and `chai` matched "chainsaw".
   - Our moods (`gussa`, `pyaar`, `chai`) and fuzzy, tagged search are built for our users.
5. **Honest states.**
   - Their states: a plain-text empty Following tab, a blank "Suggested" area, a GIF tab erroring on a working network,
     and a blank grid while the pack loads.
   - Ours: `EmptyState` with actions, `InlineError` with retry, pull to refresh and an end-of-feed footer.
6. **Credit, AI labels and takedown.** Each Discover sticker carries source credit and an AI label, and every pack and
   sticker can be reported.
7. **Pack management.** We have reorder, rename, `.wastickers` import and export, save all to gallery, follow updates
   for saved packs, and undo snackbars.
8. **The 18+ lane is gated and blurred.** None was seen there.
9. **Nothing is paywalled.** Their filters, several fonts, gradients and templates are paid. Ours are free.

## 5. Build plan

These are the rules for every item:
- No ad gates, no watermarks and no paid-only tools.
- 18+ content stays clothed humour only, and is blurred until the user opts in.
- Use our tokens: Spacing xs 4, sm 8, md 12, lg 16, xl 20, xxl 28 · Radius sm 10, md 14, lg 20, xl 28, pill 50 · type
  `titleMedium` 15/20, `bodySmall` 12/16, `labelSmall` 11/13.
- Use our icons and our palette (ink, volt, paper and violet).
- Backend changes are additive migrations, each tested in `backend/supabase/test/migrations.test.mjs`.
- UI changes get a `UiSnapshotTest.kt` case. A feature is claimed in `docs/STATUS.md` only after its test or device
  check.

### P0: do first

**P0-1 `PackRow` and the formatters.** This replaces `RemotePackCard` (`ui/ReactionHome.kt`).
- **Layout** (384 dp):
  - full width, with 16 dp side and 12 dp top padding and 20 dp bottom padding, so about 140 dp tall;
  - no card fill or corners;
  - rows separated by a 0.5 dp `outlineVariant` divider inset 16 dp.
- **Line 1.** The title in `titleMedium`, one line with ellipsis, using `weight(1f, fill = false)`. 8 dp after it, the
  age in `labelSmall` `onSurfaceVariant`.
- **Line 2** (2 dp below). `bodySmall` `onSurfaceVariant`: `{credit} · {N} saves`, then `· moving` and `· 18+` when they
  apply.
  - Hide the save count below 20 and show `new` instead when the pack is under 7 days old.
  - `{credit}` is the pack's main source, or "StickerDock" for our own packs.
- **Add pill** (top right, aligned with the title):
  - 64 × 32 dp visible, Radius.pill, `surfaceContainer` fill, our add icon at 16 dp and "Add" in `labelLarge`;
  - a 48 dp hit area through `minimumInteractiveComponentSize`.
  - Behaviour: it calls `DiscoverClient.savePack`, then `HostActions.addToAllWhatsApps(localId)` (WhatsApp's own
    confirm runs per target).
  - States: `Add` → a 16 dp spinner → `Added ✓` (muted). It shows `Save` when no WhatsApp is installed.
- **Thumbnails.** A Row with `spacedBy(10.dp)` holding 5 × `weight(1f).aspectRatio(1f)`, which gives 62.4 dp at 384 dp.
  - No background or clip, `ContentScale.Fit`. Animated stickers play in place, because `AnimatedImageDecoder` is
    already registered.
  - Before load: a `surfaceContainer` square at 40% alpha with Radius.sm. Crossfade in over 150 ms.
  - The 18+ rule (`blurred`) stays as it is.
- **Taps.** The whole row (thumbnails included) opens the pack page (P0-3). Long-press does the same.
- **Formatters.** A new `core/Formats.kt`, with unit tests in `jvmTest`:
  - `compactCount(n)`: `792`, `1.1K`, `39.2K`, `370K` (drop `.0`), `1.2M`;
  - `ago(iso, now)`: `16h`, `7d`, `2w`, `6mo`, `1y`, and `now` under 1 h.
- **Backend.**
  - Add `preview_paths text[]` (the first 5 stickers in order) to the `discover_packs` view. This removes the N+1
    `packStickers` call per card.
  - Add a `pack_saves` counter column, with an anonymous `count_pack_save(p_pack uuid)` RPC that has the same
    flood guard as `report_content`. No user ids are stored.
- **Files:** `ui/ReactionHome.kt`, `ui/DiscoverScreen.kt`, `discover/DiscoverClient.kt` (`RemotePack.previewPaths`,
  `saves`, `credit`), the new `core/Formats.kt`, and a new migration.

**P0-2 Discover becomes a vertical pack feed.** In `ui/DiscoverScreen.kt`:
- Replace the 280 dp `LazyRow` of cards with a single `LazyColumn`, in this order:
  1. `SearchPill`;
  2. the category `ChipRow`;
  3. `PillTabs` (40 dp) with **Packs** and **Stickers**.
- **Packs** is the default tab: an endless list of `PackRow`s, paged 20 at a time through a new
  `discover.packs(offset, limit, category)` call, with the existing `FeedPager` pattern, pull to refresh, `InlineError`
  with retry and the end footer.
- **Stickers** is the existing trending grid.
- The category chip filters both tabs.
- On Home, "Fresh packs" shows 3 `PackRow`s and a `SectionRow` action, "See all", that opens Discover.
- **Backend:** add an `offset` and a category argument to the packs query (`discover_packs`), ordered by saves, then
  recency.

**P0-3 A full pack page for Discover packs.** This replaces `PackPreviewSheet` as the default.
- **Route.** Add `RemotePackRoute(id)` in `ui/Root.kt`. Pack links and codes (`core/DeepLink.kt`) open this page too.
  Long-press a row to keep the old sheet as a quick peek, if wanted.
- **Opening.** Render the header **immediately** from the list's `RemotePack`, while the stickers load.
- **Top bar.** `DockTopBar` (56 dp) with back and ⋮ (Copy pack code, Share link, Report).
  - When the header leaves the screen (`firstVisibleItemIndex > 0`), fade the title into the bar over 150 ms.
- **Header** (16 dp inset):
  - the title in `headlineSmall`, up to 2 lines;
  - the meta line in `bodySmall`: `{N} stickers · {saves} saves · moving · 18+`, followed by a **code chip**. The chip
    is 28 dp, Radius.pill, `surfaceContainer`, showing the code and a 14 dp copy icon. On tap: snackbar "Code copied —
    paste it in Discover search to open this pack".
- **Credit row.** 56 dp, `surfaceContainer`, Radius.md, showing "Credit: {source}" plus "+N more" when there are
  several. Tapping it opens a sheet listing the sources with a "Request removal" action. That action goes into the
  existing report flow with the reason preset, and the takedown also blocks re-ingestion (owner decision).
- **Grid.**
  - `GridCells.Fixed(3)` with 16 dp padding and 8 dp spacing, giving 112 dp cells.
  - Use `StickerTile(framed = false)`: no fill, a 12 dp inset (an **88 dp image**), with selection shown as a 2 dp
    volt ring.
  - The tray sticker keeps the existing Cover badge.
  - While loading, show `StickerTilePlaceholder` (a 40% `surfaceContainer` square, Radius.md) in the expected count.
    This is never a blank grid.
- **Footer.**
  - `Updated {d MMM yyyy}` in `labelSmall`, centred, from `updatedAt`;
  - a `SectionRow` "More like this", then up to 10 `PackRow`s;
  - then a text button, "More in {category}", that opens Discover filtered to that category.
- **Bottom bar.** The existing `AddBar`, made to **float**:
  - 16 dp side margins and 12 dp above the dock, a 52 dp pill, and a 52 dp round Share;
  - shadow elevation 6 dp, no divider;
  - list bottom padding of 96 dp so the last row clears it.
  - Keep the per-WhatsApp status text and the under-3 and over-30 states.
- **Backend:** add `related_packs(p_pack uuid, include_adult bool, max_rows int)`. It matches the same category first,
  then tag overlap, excludes the pack itself, and orders by saves, then recency.
- **Files:** `ui/PackScreen.kt` (extract `PackHeader` and the grid so local and remote packs share them),
  `ui/DiscoverScreen.kt`, `ui/Root.kt`, `ui/Components.kt` (`framed` parameter and placeholder), `ui/Brand.kt`
  (collapsing `DockTopBar` title), `discover/DiscoverClient.kt`, and a new migration.

**P0-4 A sticker page with "More like this".** In `ui/DiscoverScreen.kt`, used by the Library sheet later:
- **Container.** A full-height sheet (`skipPartiallyExpanded`), or a route. The page keeps an internal back stack, so
  tapping a related sticker replaces the content and Back returns to the previous one.
- **Preview.** A 200 dp sticker centred on a 232 dp `surfaceContainerLowest` square, Radius.xl.
- **Under the preview:**
  - the credit and the "AI-generated" label (`labelSmall`);
  - "From pack: {title} ›", which opens P0-3, when the sticker belongs to a pack.
- **Actions** (a 52 dp row): **Send** (filled, `weight(1f)`), **Save** (outlined, 52 dp circle, ★ when saved), **Add to
  WhatsApp** (outlined, 52 dp circle), and ⋮ with Report. There is no ad and no watermark.
- **Related.** A `SectionRow` "More like this", then `GridCells.Fixed(3)` with `framed = false` tiles, 30 at a time.
- **Swiping.** Swipe left or right to move through the grid the user came from (they cannot).
- **Backend:** add `related_stickers(p_sticker uuid, include_adult bool, max_rows int)`. It uses tag and category
  overlap, excludes the same `sha256`, and orders by similarity, then recency.
- **Files:** `ui/DiscoverScreen.kt`, `discover/DiscoverClient.kt`, and a new migration.

**P0-5 The creator: cut first, then pick a look.** In `app/androidApp/src/main/kotlin/app/stickerdock/android/create/`:
- **Step 1, Cut.**
  - Run `Cutout.subject` **automatically** when the photo opens. If it fails, show the full photo with an inline note
    ("No clear subject — using the whole photo").
  - The canvas is 1:1 on the existing checkerboard.
  - The tool row has 56 dp cells, each with a 24 dp icon over an 11 dp label: **Auto**, **Lasso** (new: closed path to
    mask), **Erase**, **Bring back** and **Whole photo**.
  - The brush-size ladder shows only for Erase and Bring back.
  - The top bar has back, undo, **redo** (new, in `BrushMath`) and "Next".
- **Step 2, Pick a look.**
  - Horizontal rails of **live previews of the user's own cutout**, rendered by `StickerComposer` at 96 dp with 10 dp
    gaps:
    - **Captions:** our own Hinglish starters, about 8 of them, top or bottom;
    - **Outline:** none, thin white, thick white, or ink;
    - **Background:** transparent, or our palette tints.
  - Render the previews off the main thread, at a 256 px preview size, cached per recipe.
  - Tapping a tile applies it. A "Use as is" outlined button skips the step.
- **Step 3, Finish.** The current caption field, top or bottom, and Save to pack.
  - Add a **discard dialog** on back: "Leave without saving?" with "Keep editing" and "Leave".
- **Files:** `CreateStickerActivity.kt` (step state), `StickerComposer.kt` (extend `CreateRecipe` with `outlineWidth`
  and `background`), `TouchUp.kt` (lasso, redo), `BrushMath.kt`, `CaptionLayer.kt`.
- **Tests:** composer determinism (preview equals saved), and `BrushMath` redo.

**P0-6 Search that remembers and finds packs.** In `ui/DiscoverScreen.kt`:
- **Focused and empty.** Show "Recent" with up to 10 removable 32 dp chips and a "Clear" text button, stored locally
  (settings store). Below them, a "Try" row of 6 mood chips (`MOODS`), so the area is **never blank**.
- **Results.** `PillTabs` with `Packs · N` and `Stickers · N`. Remember the last tab used.
  - When the text is a pack code (P1-8) that resolves, show a 72 dp code card at the top: the title, 5 thumbnails and a
    chevron.
- **No results.** "Nothing for “{q}” yet. Try a mood like gussa, or an emoji" with mood chips. Never an empty screen.
- **Backend:** add a `search_packs(q, include_adult, max_rows)` RPC that uses the same trigram, full-text and substring
  matching as `search_stickers`, over the pack title, category and its stickers' `search_text`.
- **Files:** `ui/DiscoverScreen.kt`, `ui/Brand.kt` (`SearchPill` focus state), `discover/DiscoverClient.kt`, and a new
  migration.

### P1: next

**P1-7 Per-tab back stacks and reselect.** In `ui/Root.kt` and `ui/Brand.kt`:
- Give each `HomeTab` its own `NavHost` and `NavController`, kept in the existing `rememberSaveableStateHolder`. Pack
  routes then live inside a tab, not globally.
- Add `onReselect` to `DockBar`. On reselect:
  - on an inner screen, pop to the tab's root;
  - at the root, `animateScrollToItem(0)`;
  - at the root and already at the top, refresh (Discover).
- Expose this as a `SharedFlow<HomeTab>` that the screens collect.

**P1-8 Short pack codes and a share sheet.**
- **Code.** Add `packs.short_code` (6 characters from an unambiguous alphabet with no 0/O/1/I/L, unique, generated on
  publish), plus a `pack_by_code(code)` RPC.
- **Parsing.** `core/DeepLink.kt` `fromSearch` accepts `^[A-HJ-KM-NP-Z2-9]{6}$` without case. A word that happens to
  match only shows the code card when the lookup hits.
- **Share sheet** for packs (a `ModalBottomSheet`):
  - "Add to" with our `AddBar` button;
  - "Share" with 56 dp `surfaceContainer` circles: Copy code, Copy link, `.wastickers`, and More (the system share
    sheet).
- **Files:** `core/DeepLink.kt`, `ui/PackScreen.kt`, `ui/DiscoverScreen.kt`, and a new migration.

**P1-9 Collapsing header with pinned search.** On Discover and Home:
- Make the `SearchPill` and `ChipRow`/`PillTabs` a `stickyHeader` on the paper background.
- The title row (`DockTopBar`) uses `TopAppBarDefaults.enterAlwaysScrollBehavior()`.
- **Files:** `ui/DiscoverScreen.kt`, `ui/ReactionHome.kt`, `ui/Brand.kt`.

**P1-10 Category bubbles.** Add a `CategoryBubble` in `ui/Brand.kt`:
- a 64 dp circle in a 72 dp cell, with an 11 dp label;
- the circle shows **the current top sticker of that category** on a tint from our palette, so it needs no new art.
- **Discover:** a row of 5–6 bubbles above the chips, for the strongest categories. **Home:** the same for `MOODS`.
- Tapping a bubble filters the feed by category (we tag categories, so no OR-query trick is needed).

**P1-11 Creator finish tools.** In `create/`:
- **Text layer:** drag, pinch and rotate; 3–4 bundled open-licence fonts (check licences first); 8 swatches from our
  palette; a fill or outline toggle.
- **Emoji layer:** uses the system emoji font.
- **Background:** transparent, solid or photo.
- Everything is free.

**P1-12 Loading that never goes blank.**
- Use `StickerTilePlaceholder` everywhere a grid loads (Library first page, pack page, sticker page related).
- Show the header first from cached data.
- **Files:** `ui/Components.kt`, `ui/LibraryScreen.kt`, `ui/PackScreen.kt`.

**P1-13 "Not for me" on a pack.** Put it in the pack ⋮ and on long-press of a row.
- It hides the pack locally and lowers that category in "More like this" ordering. It is local only, with no backend
  profile.
- Undo snackbar: "Hidden. You won't see this pack here again."

### P2: later

- **P2-14 Search filters.** A sheet with Sort (relevant, new, most saved), Still or moving, a minimum-stickers slider
  (5–30) and Language (Hinglish, Hindi, English, Tamil, Telugu…). This needs language tags from the worker
  (`backend/worker/stickerworker/vocab.py`).
- **P2-15 One own-feature card.**
  - A single dismissible 96 dp card on Home, Radius.lg, that promotes *our* features only (keyboard, make a sticker,
    add to every WhatsApp).
  - No carousel and no third-party promos. Dismissal is stored in settings.
- **P2-16 Source pages.** Tapping a credit lists that source's stickers and packs, with the takedown link.
  There is no follow.
- **P2-17 "Start from a look" in `CreateSheet`.** One rail of 72 dp sample looks (from P0-5 recipes) that open the
  creator with the look preselected.
- **P2-18 "From Discover" history.** In the Library Packs tab, group saved Discover packs under month headers
  (`labelSmall` caps). **Files:** `ui/LibraryScreen.kt`.
- **P2-19 Not worth building.** A Unicode font tab, follower and like counts (we have no accounts), PLUS-style paid
  locks, promo carousels, and ad-gated saves.

### Top 10 by value

| Rank | Item | Why it ranks here |
|---|---|---|
| 1 | P0-1 `PackRow` and formatters | Used on Home, Discover, search and related packs; the biggest visual gap |
| 2 | P0-3 Full pack page | Turns a sheet into a destination; floating Add, code chip, credit and takedown, related packs |
| 3 | P0-2 Discover vertical feed | Replaces a cramped carousel with 40 dp thumbnails |
| 4 | P0-5 Creator auto-cut and looks | The core "AI sticker factory" moment; fastest route to a good sticker |
| 5 | P0-4 Sticker page and related | Closes the last dead end and keeps people browsing |
| 6 | P0-6 Search: recent, packs, never blank | Repeat visits and pack discovery |
| 7 | P1-7 Per-tab stacks and reselect | Needed once pack pages live inside tabs |
| 8 | P1-8 Short codes and share sheet | Sharing packs by voice or chat; fixes the UUID "code" |
| 9 | P1-12 No blank loading | Cheap and very visible; fixes one of their weak spots |
| 10 | P1-9 Collapsing header with pinned search | Search and filters always one tap away in long feeds |

## 6. Second tour (2026-12-08)

This section covers what the first tour did not reach: animated stickers from feed to editor, 18+ handling, search
edge cases, more pack-page states, and creator profiles and collections. Sections 1–5 stay as written. Where this tour
contradicts them, 6.8 says so.

### 6.1 Method and side effects
- **When and what.** 8 Dec 2026, Sticker.ly **3.29.0** (versionCode 1032900, unchanged since the first tour), on the
  same Galaxy S24 Ultra over USB debugging. The screen (384 × 832 dp) and the measuring methods are as in section 1.
- **Test media.** Two synthetic test-pattern clips (640 × 640, 15 fps, 3 s and 12 s) with a large seconds counter
  were pushed to a test folder for the video steps. The counter is how trim lengths were measured. The clips, their
  folder and their media-index entries were deleted afterwards. The video picker's grid also showed the owner's own
  videos. None was opened, and the screenshots that showed them were deleted.
- **What I did not touch.** Everything listed in section 1. In addition:
  - the animated editor was left through its own discard dialog, so nothing was saved;
  - the paid "AI Cut" option, the "Give Feedback" circle and the filter screen's Apply were not tapped;
  - Hide, Report and Block were only read in their menus.
- **Side effect, for the owner.** My test searches were added to the recent-search list, and I removed each one with
  its ×. Because the list keeps about nine entries, adding them pushed the oldest earlier entry out. I did not re-add
  it, because that would have meant running that search again on the owner's account.
- **Evidence.** Screenshots and dumps are kept only in the session scratchpad, not in the repo.

### 6.2 Animated stickers: how they are shown
- **No label anywhere.** Pack rows, pack pages and search grids draw no badge, label or count for motion. An animated
  pack page ("Flork Meme GIF", last updated 15 May 2026) is laid out exactly like a still one. Motion is the only
  signal, so creators put it in the title: "GIF", "animated", "anim".
- **Where "animated" does appear.** In two places only: the Sticker Type option of the search filter (6.5) and a
  built-in "Liked Animated Stickers" collection (6.7).
- **A moving sticker's page is cut down.** It has two icons, Like and Add to collection (34.1 dp at a 70.4 dp pitch),
  and **no Download**. Its ⋮ has Hide and Report, and **no Share**. So a moving sticker cannot be saved or shared on
  its own; the only way out is adding its whole pack to WhatsApp. Still stickers have both (2.8).
- **Sound.** A 96 dp Home banner says sound stickers are not available yet. It opens an in-app web page (a Notion
  page) that says, in short: the app does not support sound, packs that show an audio icon are look-alikes that will
  be taken down, and users should report them through ⋮ → Report. The page's iOS screenshot shows an extra pack menu
  item for problems adding to WhatsApp, which the Android menu does not have.
- **Look-alike packs are still live.** A pack titled "Stickers+Audio" (11 days old, 22.8K downloads, 189.1K views) is
  made of clips from a short-video app, with that app's watermark and no credit. Another, titled "con audio", was
  22 hours old. The app drew no speaker badge on either; any speaker icon is part of the art.
- **Ours today.** `StickerTile` (`ui/Components.kt`) puts a "GIF" badge on moving stickers, and pack meta lines add
  "· moving". Mine has Still and Moving filters; Discover has none. A single moving sticker can be sent, shared and
  saved to the gallery as an animated WebP (`AndroidHost.kt`). On the QA build on 8 Dec, Send on a moving sticker
  opened the system chooser with the WebP.

### 6.3 Animated stickers: how they are made
The path is Create → Animated → pick → Trim → Cut → editor → Save.
- **Picker.** A sheet titled "Recents": 3 columns of 126.4 dp cells with a duration label on each video (`0:03`), a
  "Select" button (95.5 × 52.3 dp) for picking several, and Library and GIF tabs (192 × 42 dp each). There is no AI
  Cut toggle, unlike the still picker (2.9).
- **Trim screen.** Dark (#111111), with "← Trim" at the top left and an accent "Done" at the top right.
  - A 384 dp square preview loops the selected window.
  - Near the bottom is a filmstrip about 60 dp tall and 343 dp wide at a 20 dp inset, with a white window frame and
    handles about 16 dp wide.
  - There is **no time readout** or length label, and no speed, frame-rate or sound control.
- **Limits**, read from the test clips' own counter:
  - The longest window is **about 5 s**. On the 12 s clip the preview counts 0 to 4 and wraps, and dragging the
    right handle further does not grow the window.
  - The shortest is **under 1 s**, about 0.5 s.
  - A 3 s clip is selected whole by default.
  - The APK review's limits (video up to 1 min, GIF up to 10 s) are input limits *(not verified live)*. The output is
    about 5 s at most.
- **Cut step.** The loop plays above two 88 dp tiles, "Original" and "AI Cut" (with a paid crown; not tapped), and
  "Add" sits at the top right. Unlike the still flow (2.10), no template step follows.
- **Editor.** An X, a 57 × 32 dp accent "Save" pill, and the still editor's tools as 40 dp icons at an 88 dp pitch:
  Add, Text, Emoji, Sticker and GIF Sticker (both with a FREE badge) and Background. A 50 dp ad slot sits under the
  tools. The Text tool is the same as in the still editor: four style chips (one paid) and colour swatches.
- **Exit.** A "Discard edits?" dialog with Cancel and Discard buttons, 53.9 dp tall. I discarded.
- **GIF tab.** The third-party GIF search still showed a connection error, even after a search, while the network
  worked.
- **Ours today** (`app/androidApp/.../create/CreateVideoStickerActivity.kt`): a start slider with a readout such as
  "Start at 0.0 s of 12.0 s", length chips of 1, 2 or 3 s, 10 fps, a caption of up to 60 characters on every frame,
  then Preview and Save. There is no filmstrip, no on-screen back and no discard guard. On the QA build, a 2 s test
  sticker came out as a 512 × 512 animated WebP of 20 frames × 100 ms, 167,654 bytes.

### 6.4 18+ and sensitive content
- **Nothing in the app.** There is no setting, age gate, blur, warning or label anywhere I looked.
  - Settings has Account, Notifications, Invite a friend, Privacy, Restore Purchase, the PLUS page, social sign-in
    links, and About (About Sticker.ly, About Content, FAQs, Log Out).
  - Privacy holds one switch, to hide your collections.
- **On paper.** About Content has three pages: the Content Guidelines, a DMCA content dispute page and a DMCA counter
  notice page. In short, the guidelines (effective 17 Apr 2024) ban nudity and sexually gratifying content, ask users
  to report through ⋮, and describe no appeal.
- **In practice.** A search for "18+" returns many packs titled "+18" with normal, unblurred thumbnails, and the
  Stickers tab is not blurred either. The top result (55.2K downloads) is an adult-titled pack whose art includes a
  photo of a toddler. The search filter (6.5) has no sensitivity option.
- **Ours today.** 18+ stays off until the user passes `AgeGateDialog`, and adult items are blurred until then. The
  worker never pairs adult text with a picture where minors may appear (`involves_minor` in
  `backend/worker/stickerworker/policy.py`, `minors_likely` in `ai/prompts.py`, tested in
  `backend/worker/tests/test_policy.py`). This is a real difference, and it should stay.

### 6.5 Search
- **Still no suggestions.** Typing ("dan") shows no list, and "Suggested For You" is still blank.
- **Recent searches.** Newest first, each removable with ×. The list keeps about nine entries, and the oldest drops
  off without notice *(inferred from one eviction)*. A category circle's OR query is stored like a typed search.
- **No results, by tab.**
  - Packs: a grey "No results found" band, then "Recommended For You" pack rows.
  - Accounts: a 230 dp "No results found" block, then recommended rows.
  - Stickers: the text only. This tab dead-ends.
- **Grey layer.** In several captures taken right after submitting, the results sat under a light grey (#E6E6E6)
  layer *(cause not verified)*.
- **Filter screen.** It is titled "Smart Search", and its controls are those listed in 2.6. Details not recorded
  there:
  - the 13 languages are Spanish, Portuguese, English, Indonesian, Malay, Turkish, German, Arabic, Italian, Hindi,
    Russian, Chinese and French, plus All;
  - Sticker Type offers All, Regular and Animated, the only place in the app where motion can be filtered;
  - the minimum-stickers heading has a spelling mistake;
  - there is no sensitivity or 18+ option.

  I closed it without applying.
- **Ours today.** Discover search finds stickers only and keeps no recent list. No results is a single line
  ("No stickers match … yet."). On the QA build on 8 Dec, the typo "drma" found nothing, although a live sticker's
  caption contains "drama".

### 6.6 Pack page details
- **Placeholders do exist.** Each 80 dp slot shows a light grey (#E8E8E8) 60.8 dp smiley until the image loads. On
  one pack, the first row stayed on placeholders after about 8 s while later rows had loaded, and the creator avatar
  stayed blank. There was no retry.
- **Paid packs.** The meta line shows a crown and "PLUS Exclusive" with the code, in place of views and downloads.
- **Tray crown.** On one pack the crown sat under the 2nd sticker, so the tray icon is not always the first sticker.
- **Counts.** The pack page still shows no sticker count. Counts do appear on creator profile rows
  ("12 stickers • 2 downloads") and on collection rows.
- **History and the add state.** History rows carry a Share pill in place of Add. A pack opened from History still
  offered "Add to WhatsApp", and the page does not say whether the pack is already in WhatsApp *(not verified either
  way)*.
- **Pack ⋮ on Android.** See pack info, Hide and Report (56 dp rows), as in 2.7.
- **Ours today.** The pack page shows "N/30 stickers", the WhatsApp state ("Not in WhatsApp yet") and a Cover badge
  on the tray sticker.

### 6.7 Creators, profiles and collections
- **Creator profile.**
  - A 153.6 dp cover with a gradient, with back, share and ⋮ in dark translucent circles.
  - An 80 dp avatar in an 88 dp ring, and a Follow pill about 120 × 36 dp.
  - The username with a verified mark, a display name, a bio and an external link (here a WhatsApp channel).
  - Follower and following counts, then two icon tabs of 192 dp each: packs and liked.
  - Pack rows here include the sticker count.
- **Profile ⋮.** Block, Report, Copy Link and Share This Profile.
- **Liked.** Three built-in collections (Liked Packs, Liked Stickers and Liked Animated Stickers) and the user's own
  collections, each with a sticker count. Each row has a 69.9 dp tile holding a 48 dp image.
- **Collection page.**
  - A note says that the first 30 stickers from the top are the ones added to WhatsApp.
  - A 3-column grid of about 89 dp images at a 122.7 × 137.6 dp pitch, with each sticker's author under it.
  - A floating "Add to WhatsApp".

  A collection is a pack the user curates from many creators, capped at WhatsApp's 30.
- **Category circles.** The 5th circle is now "Give Feedback" (not opened).
- **Ours today.** No accounts, by design. ★ Saved marks favourites in the library. Discover's Save puts a sticker in
  a "Saved stickers" pack instead, which the ★ Saved filter does not show (QA build, 8 Dec).

### 6.8 Corrections to the first tour
| Where | First tour said | Seen on 8 Dec |
|---|---|---|
| 2.2 Pack row | Stickers with sound get a muted-speaker icon | The app draws no speaker icon on rows or pack pages. What I saw was probably part of the art *(inferred)* |
| 2.7 Opening | The grid is blank, with no placeholders | Grey smiley placeholders show in each slot. One row stayed on them after 8 s |
| 2.7 Grid | A crown under the first sticker marks the tray | The crown marks the tray sticker, which can be the 2nd |
| 2.8 Sticker page | Like, Download and Add to collection; ⋮ has Share, Hide and Report | True for still stickers. Moving stickers have no Download and no Share |
| 2.13 Age gating | Not seen, may be none | Confirmed none: no setting, gate, blur or label (6.4) |
| 2.14 Video trim editor | Not reached | Reached with test clips (6.3) |
| 2.14 About Content | Not opened | Opened (6.4) |
| 2.14 GIF search, "Suggested For You" | An error; blank | Unchanged |

### 6.9 Worth adding to StickerDock
In order of value. S is about a day of work and M a few days. Every item follows the rules at the top of section 5.

1. **One "saved" that reaches WhatsApp** (M).
   - *What:* make Discover's Save and the library's ★ Saved the same thing. Give the ★ Saved view an "Add to
     WhatsApp" that builds a pack from the 30 newest saved stickers, with still and moving kept apart (a WhatsApp
     pack cannot mix them), and a line saying which 30 go in.
   - *Why:* their collection page does exactly this, so the pattern is proven. On our QA build, Save from Discover
     went to a "Saved stickers" pack that ★ Saved did not show.
2. **"Moving" as one word, and a Still/Moving filter in Discover** (S).
   - *What:* Still and Moving chips in Discover (both tabs) and in search, as Mine already has. Use one word: today
     the tile badge says "GIF", pack meta says "moving", and the library's pack picker and the WhatsApp screen say
     "animated".
   - *Why:* they show motion nowhere, so their creators write "GIF" in titles and users must open the filter screen.
     A clear label and filter cost little. The filter can start on the client; a `kind` argument on the feed and
     search RPCs is an additive migration.
3. **A filmstrip trimmer with a readout, up to 5 s when it fits** (M).
   - *What:* in `CreateVideoStickerActivity`, replace the start slider and length chips with a filmstrip of 8–10
     frames and a draggable window with 48 dp handles, and keep a readout such as "0.8–2.8 s · 2.0 s". Allow
     0.5–5 s when the result fits WhatsApp's 500 KB limit; otherwise lower the frame rate or the length, and say so.
   - *Why:* their trimmer is quick to aim but shows no times; ours shows times but not where you are in the clip.
     Our 2 s test sticker was 167,654 bytes at 10 fps, so 5 s of similar content would come to about 420 KB
     *(estimate)*.
4. **Back, a discard guard and a sound note in the video creator** (S).
   - *What:* an on-screen back; "Leave without saving?" once a trim or caption exists (reuse the P0-5 dialog); and
     one line under the preview saying that stickers play without sound.
   - *Why:* they guard the exit, and they had to publish a notice because people expected sound and look-alike
     "audio" packs misled them. Our video creator has neither.
5. **No-results that keep going** (S, part of P0-6).
   - *What:* under the no-results line, mood chips and trending stickers, on every tab.
   - *Why:* their Stickers tab dead-ends, and so does ours today.
6. **Placeholders with retry** (S, part of P1-12).
   - *What:* placeholders in every loading grid, then a tap-to-retry state on any tile or header image that has not
     loaded after about 5 s.
   - *Why:* their placeholders can stick for 8 s or more with no way to retry.
7. **Source pages shaped like their creator profile** (S–M, P2-16).
   - *What:* a cover band tinted from the source's top sticker, an 80 dp avatar or initial in an 88 dp ring, the
     name, a link to the original, counts, two tabs (Stickers and Packs), and ⋮ with Copy link and Request removal.
     No follow.
   - *Why:* the profile is their clearest credit surface, with the external link up front. We need credit and
     takedown, not followers.

**Keep as is, and do not copy their gaps:** single moving stickers that can be sent and saved on their own, the age
gate and blur, the worker's minors rule, and saves with no ads or watermark.
