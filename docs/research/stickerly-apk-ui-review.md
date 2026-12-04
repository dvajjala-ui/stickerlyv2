# Sticker.ly APK: UI, pack and export review (v3.29.0)

This adds to [competitor-teardown.md](competitor-teardown.md), which covers architecture, backend, monetisation and the WhatsApp
contract. This page covers images, sizes, how packs are referenced and exported, and the screen map. **Copy structure and
patterns only. Their names, logos, icons, illustrations, palette and copy must not be copied.**

## Method
On 4 Dec 2026 we did a read-only static pass over `base.apk` (`com.snowcorp.stickerly.android` 3.29.0, code 1032900) from
the owner's S24: an APKMODY repack re-signed with `META-INF/KEY0.RSA`, with none of the earlier MOD build's injected packages.
Pure-stdlib Python, run with `-I` and executing nothing from the APK, parsed `resources.arsc` (10,515 entries), the manifest,
all 1,472 binary XMLs (layouts, 12 nav graphs, shapes), all 261k DEX strings, and each method's `const-string`/`invoke`. That
resolves the deep-link router and export intents, even in classes obfuscated under `droom.daro.a.*`. We viewed about 60
drawables on Pillow contact sheets. *(inferred)* means read from code shape, not a full decompile.

## 1. Images and sizes
**Inventory.** 3,436 raster files, 39.1 MB (31% of the 124.7 MB APK).

| Breakdown | Count |
| --- | --- |
| `res/` formats | 2,318 WebP · 894 PNG · 231 nine-patch · 1 GIF · 1 SVG |
| Per density folder | mdpi 616 · hdpi 735 · xhdpi 771 · xxhdpi 588 · xxxhdpi 554 · ldpi 93 (SDKs only) · nodpi 19 · plain `drawable/` 486 (mostly XML) · anydpi 89 |
| App-owned names (~776) | ~515 WebP sets at all 5 densities (460–530 files per density) · ~224 XML (86 `shape_`, 39 `selector_`) · 19 nine-patch · 25 PNG · 1 GIF loader · 7 launcher mipmaps |

**Icons are raster WebP, not vectors.** The largest files are promos: fonts 3.9 MB, onboarding 0.65–3.2 MB per page, paywall
covers about 1.3 MB. `assets/` holds only ad-SDK HTML/JS, `emojis.json` and `unicode_styles.json`.

| Asset group | What ships (none of this art may be copied) |
| --- | --- |
| Tab bar | `btn_gnb_{home,search,create,unicode,my,history,like,noti}` + `_select`/`_dark`, 102 px@xxhdpi = 34 dp |
| Onboarding | 4 animated WebPs, 750×1000 (3:4), 16–114 frames each |
| Empty states | `img_empty_my/collection/gallery*`, `pack_my_empty` (a plus in a ring), `pack_others_empty`: each one flat light-grey glyph |
| Placeholders | `img_thumb_empty` (dark checkerboard), `bg_cover_loading`, `img_share_thumb` (62 dp white rounded tile with shadow) |
| Badges | `ico_official` (blue verified rosette), `ico_hot`, `ico_new` (4 dp red dot), `ico_list_animated` (play chip), `bdg_plus`, `ico_private`/`ico_public_*`, `ico_pack_end_tray` (a crown on the tray sticker) |
| Add-to-WhatsApp | `bg_btn_whatsapp` green nine-patch pill + grey `bg_btn_inactive`, `btn_{list,popup,viewer}_whatsapp`, ad-gated `*_small_ad`, a paid variant tinted `#6962FF` |
| Share grid | `btn_share_{whatsapp,telegram,instagram,instagramstory,fb_messenger,facebook,snapchat,twitter,message,copylink,packcode,more}`: 58 dp light-grey circles, dark glyphs |
| `res/raw` | `logo_whatsapp_tray{,_animated,_like_tray}.webp`: 192×192 default trays (squircle; the variants add a play badge or a heart) · `img_whatsapp_empty.webp`: transparent 512×512, **50 B** · `…empty2`: 2 frames, 1.2 KB |
| Other | `img_watermark_512/1080`: white logotype stamped on saves · 20 display TTFs for text stickers |

**Visual language.** Icons are monochrome `#222` lines with rounded caps, about 2.5 dp stroke at 34 dp; outline means inactive,
filled means selected. **Create** is the only coloured tab (a filled blue circle, white plus). The art is photo-meme cutouts of
cats and real people, plus localised 324×168 px category banners, on a white canvas with a `#DEE4F7` home header. Palette:
primary `#2E5FFF`, secondary `#FFA800`, WhatsApp `#33D651`, Telegram `#29A0D3`, PLUS `#6962FF`, destructive `#FF5656`, text
`#222`. Type is system sans-serif, named weight + size (`R11`, `M15`, `M22`, `B17`; 9–30). **Sizes are in `dp`, not `sp`, so
text ignores the user's font scale.**

| Surface | Concrete values (from `dimen` and layout XML) |
| --- | --- |
| Tab bar / app bar | 5 × 20% width, 50 dp touch row, 34 dp icons, 10 dp labels, 1 dp divider, 5 dp badge dot / 56 dp |
| Home | 56 dp search bar (8 dp radius, 1.5 dp stroke); 45 dp tab strip on a white sheet with 20 dp top corners |
| Pack row (home, For you, search) | **139 dp** tall: name 15 dp, meta 11 dp (author · downloads), **5 thumbnails at 58 dp** (10 dp above, 24 dp below), 30 dp action pill at top right; rows split by a 6 dp `#F9F9F9` band + 0.5 dp line |
| Pack detail grid | **90 dp** target cell (`sticker_list_item_width`); the span is computed in code, giving 4 columns at 360–412 dp *(inferred)*; reorder grid 111 dp (3 columns); tray crown inset 3 dp; 1:1 "Add sticker" cell |
| Pack detail header and bar | Name 22 dp, then views · downloads · **pack code + copy**; creator card (8 dp corners, 36 dp avatar, 28 dp Follow); list padded 135 dp above a fixed **76 dp export bar** (full-width green pill + 74 dp round Share) |
| Sticker detail | White card 360:184 with the sticker 1:1, 10 dp inset; 34 dp action icons spaced 36 dp (48 dp on screens ≥360 dp wide); 50 dp export button; related stickers in **3 columns** |
| Single-sticker grids | Feed, liked, home sticker tab, GIFs: **2 columns**; tile 1:1 on `#F9F9F9`, 15 dp corners, 16 dp image inset |
| Sheets and share | Sheets: 20 dp top corners, 40×4 dp handle, **56 dp rows**, 16 dp inset · Share screen: 172 dp frame / 120 dp image, 48 dp Copy link, 48 dp code pill (25 dp corners) · Single save: 174 dp preview on `#222` |
| Corner radii | 2, 4, 8 (cards, search), 15 (pills, tiles), 17, 18, 20 (sheets), 25 dp |

## 2. How packs are referenced
**Manifest.** `SchemeEntryActivity` is exported (singleTask) for `VIEW`+`BROWSABLE` on `scheme="stickerly"`, any host; the
code also accepts `stickerlyb://`. **There is no `https` filter or verified App Link**, so `sticker.ly` web links open the
browser, which must bounce to `stickerly://` or the store. **There is no `ACTION_SEND`/`SEND_MULTIPLE` receiver**, so nothing
can be shared into the app.

`SchemeDispatcher` routes 21 host-keyed factories to a `LaunchMode`:

| URI | Opens |
| --- | --- |
| `stickerly://pack/<packId>` | Pack detail; adding `?sticker=<i>` opens that sticker instead (`StickerLaunch`) |
| `stickerly://download?packId=<packId>` | Pack detail (`PackLaunch`) |
| `user/<id>` · `collection/<id>` · `usercollection` · `template/<id>` · `notifications/<packId>` | Profile, collection, template, new-pack notice |
| `search?keyword=` · `settings?place=` · `webview?url=` · `newsticker?type=basic` | Search, a Settings section, the in-app browser, the editor |
| `home?tab=foryou\|following\|artists\|status\|sticker` · `my?tab=usercollection\|private\|public` | A home tab or a profile tab |
| `newpack` · `editprofile` · `login` · `plus` · `unicode` · `history` · `tabetc/<x>` · `default` | Single-purpose screens |

**Providers.** `…stickercontentprovider` is exported behind `readPermission com.whatsapp.sticker.READ` (routes `metadata[/*]`,
`stickers/*`, `stickers_asset/*/*`). Writes throw "Not supported"; it serves `image/webp` (`image/png` for `tray.png`), still
emits the legacy `avoid_cache` column, and labels the publisher `"Sticker.ly * …"`. `…fileprovider` exposes `cache/share`,
`files/image_files`, `Pictures/sticker.ly/share` and `DCIM/Camera`. `<queries>` lists `com.whatsapp`, `.w4b`,
`com.gbwhatsapp`, `com.yowa`, `com.fmwa` (mods), Telegram, Instagram, Twitter and Snapchat.

**Pack identity.** The server-issued `packId` *is* the user-visible **pack code**. Search has a `UiTypePackCode(packId)` result
and an "Enter pack code" field. Pack info shows "Sticker pack link" plus "Sticker pack code", and the header offers "Copy
code". Room keeps a local `id` (TEXT PK) separate from `packId`, which stays null until the pack is uploaded.

| Room table | Columns |
| --- | --- |
| `packs` | `name`, `owner`, `authorName`, `website`, `resourceUrlPrefix`, `resourceVersion` (int), `resourceZip`, `resourceFiles`, `trayIndex`, `shareUrl`, `isPrivate`, `isAnimated`, `isDirty`, `telegramScheme` |
| `stickers` | `resourceFile`, `stickerId`, `tags`, `isLiked` |

The server model adds `privatePack`, `isPinned`, `isPaid`, `exportCount`, `viewCount` and `endNewmarkDate` (NEW-badge expiry).
Each sticker has `*.tiny.webp`/`*.tiny.png` thumbnail siblings, and collections export under a `c_` id prefix *(inferred)*.

**Share links and visibility.** **`shareUrl` is supplied by the server per pack**; the client never builds it (base
`https://sticker.ly`, path not in the APK). The share text is "Get this sticker pack and also make your own!" plus the URL; the
WhatsApp variant is "Tap to download stickers\n<url>". A private pack is "not in your profile, not searchable; only users with
the link or pack code can view". **Allow search** is a separate toggle, alongside Pin to profile and PLUS-only paid packs
(which get a purple export button).

| Export | How (3.29.0) |
| --- | --- |
| WhatsApp | `ENABLE_STICKER_PACK` with `sticker_pack_id`/`_authority`/`_name`. With several WhatsApps it shows a chooser ("Add to whats app") and `WhatsAppSelectorReceiver` logs the pick. Modes `ADD_PACK`/`ADD_COMPOSED_PACK`. Errors `already_added`/`pack_validation`/`unknown_exporting`/`activity_not_found`. Often **ad-gated** ("Watch 1 Ad") |
| WhatsApp, under 3 stickers | **Padded with the blank `_0702empty0203sticker7467_` filler**; liked stickers export with a heart tray ("Up to 30 … from the top") |
| Telegram | Per-pack `telegramScheme` from the server → `ACTION_VIEW(Uri.parse(…))` at `org.telegram.messenger`; no on-device conversion |
| Signal / iMessage | Signal absent (the 3.43.0 teardown saw it) / iMessage only in iOS-shared strings |
| `.wastickers` or zip | No export; zip is used only to *download* a pack (`resourceZip`) |
| Single sticker | **`image/png`** via `ACTION_SEND` + `EXTRA_STREAM` from FileProvider `cache/share`; IG Story via `com.instagram.share.ADD_TO_STORY`. Targets: WhatsApp, IG Story/feed, Facebook, Messenger, Twitter, Snapchat, Telegram, More. A pack shares as a `text/plain` link |
| Save to gallery | MediaStore `Pictures/` (images) and `DCIM/` (Status videos). **Watermarked for free users**; PLUS saves clean, in high resolution |

## 3. Single-sticker vs pack actions
| Applies to | Actions (from strings and layouts) |
| --- | --- |
| One sticker (viewer) | Like · **Download** ("Save to…" pack picker + New Pack) · **Save** to Collection · **Add to WhatsApp** (50 dp) · Share · See more (pack) · Report |
| One sticker (own pack, sheet) | Share · Edit tags · **Set as tray icon** · Delete sticker · Hide · Report |
| Single-save screen | **Save to gallery** (watermarked) · Save to… pack list · also "Save all", "Save Image", "Copy" |
| A pack | **Add to WhatsApp** pill + round **Share** (→ sheet: "Add to" WhatsApp/Telegram, then an app row) · Like |
| A pack (share screen) | Copy link · pack code + copy · Get Pack |
| A pack (own-pack menu) | Edit order · Edit pack · Private on/off · See pack info · Delete pack ("also deleted from WhatsApp") · Hide · Report |
| A pack (info screen) | Edit name, author, website; shows link + code · Pin to profile · Allow search |

**Report reasons.** Harassment, self-injury, intellectual property, nudity, spam, "unauthorized use of my photo", violence, plus
a second set of 8 (impersonation, hate, spam, lewd, threats, self-harm/terror, other). Settings has **Content Dispute (DMCA)**
and **Counter Notice (DMCA)**.

## 4. Screen inventory (navigation graphs and strings)
| Screen | What it holds |
| --- | --- |
| Bottom tabs | Home · Search · **Create** (centre, blue) · Fonts (stylised Unicode text) · Profile |
| Home | Logo, "Get PLUS" pill, settings, search field. Tabs: For you · Trending · Following · Creator · Status (WhatsApp Status videos) · Sticker. For you mixes curation rows, "Most popular in %s", "You looked for…", shortcut banners, suggested users |
| Search | Recent/trending searches · results **Packs / Stickers / Accounts** · Smart Search filters (sort, type, language, minimum stickers, search by pack or creator) · pack-code lookup · Tenor/GIPHY GIFs |
| Create | Type sheet (Regular · Animated · Templates · AI Avatar) → gallery (≤30 items, video ≤1 min, GIF ≤10 s) → editor (AI Cut, Lasso, Rectangle, Full, Brush/Erase, Text with 20 fonts, Emoji, Background, Trim) → save single or multi → **Create pack** (name + Private toggle) |
| Pack screens | Pack detail (`StickerListFragment`) · sticker detail (`PackStickerDetail`/`EachStickerDetail`) · Share · Pack info · Edit · Reorder · Edit tags |
| Profile and more | Profile tabs: packs, collections, private packs, private collections, history (backup); liked packs/stickers; custom collections; follow lists; blocked. Settings: account, backup, downloads, notifications, privacy, FAQs, DMCA, log out, delete account. Notifications list. PayWall/PayBenefit |
| Onboarding | ToS agreement → **4-page onboarding paywall** (the animated WebPs: "The #1 Sticker App. Even better." → "No ads, no limits…" → "personalized & smart search" → "1000+ templates") → notification pre-permission ("Stay Up to Date!") → username at sign-in (becomes the default pack author) → coach marks |

## What StickerDock should copy structurally / do differently
**Copy (structure only)**
1. **Sticker deep link.** Add `stickerdock://pack/<id>?sticker=<n>` next to the storefront's `?pack=<id>` (extend
   `core/DeepLink.kt` and its tests).
2. **Pack code.** Show our pack id as a copyable "pack code" in the pack header and in Pack info. Let Discover search accept a
   pasted code or link.
3. **Discover pack cards.** A 139 dp row: name + meta, **5 thumbnails at 58 dp**, one action pill, and a NEW badge with an
   expiry date.
4. **Tile sizes.** Pack detail targets **90 dp** cells: 4 columns on the S24's 412 dp, where our `Adaptive(80.dp)` gives 5.
   Single-sticker feeds use 2 columns, related stickers 3. Tiles have 15 dp corners and an 8–16 dp inset.
5. **Pack screen.** A fixed bottom bar (WhatsApp pill + round Share) with list padding so nothing hides behind it; a tray badge
   and "Set as tray icon" in the sticker sheet; a generated default tray, with a play badge for animated packs.
6. **Two separate toggles: Private (link/code only) and Allow search (listed in Discover).** Their report reasons + DMCA and
   counter-notice entries fit the takedown flow in [CONTENT_POLICY.md](../CONTENT_POLICY.md).
7. **WhatsApp chooser.** When several WhatsApps are installed, use a chooser with a result callback so we learn which one got
   the pack (for "WhatsApp everywhere" sync). Also detect `com.yowa`/`com.fmwa`, without promoting them.

**Do differently**
1. **Interop.** Keep `.wastickers` export **and** import, and our `SEND`/`SEND_MULTIPLE` receivers. Sticker.ly has neither.
2. **Single-sticker share.** Keep the direct WhatsApp send (`image/webp.wasticker`) and add a **PNG** share for IG Story,
   Snapchat and X.
3. **App Links.** Ship verified **https App Links** for the storefront so `?pack=` opens the app directly, with no browser bounce.
4. **Monetisation and accessibility.** Never ad-gate Add to WhatsApp, never watermark saves, and use `sp` for text.
5. **Under-3 packs.** No invisible padding stickers: they pass validation but show as blanks in WhatsApp. Prompt "add N more".
6. **IP.** Their tab icons, logotype, **blue peeled-corner smiling-sticker mark**, meme/photo art, palette and copy stay theirs.
   Keep our `Brand.kt`, `Theme.kt` and marks clearly distinct.
