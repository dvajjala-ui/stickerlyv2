# The live database: settings, changes by hand, how to undo

What a new person would not find in the code. Read from the live project on 25 Dec 2026. Write every change made by hand here.

## Settings that differ from the code's defaults or decide a lot
Rows of the table `settings`. The admin changes them, except `metadata`, `embeddings`, `editor` and `cloud_backup`: change those in the table itself.

| Row | Live value | Means |
|---|---|---|
| `publish_policy` | `auto_publish` on, `adult_lane` on, `politics` and `celebrities` publish | What passes the fixed checks goes public, also 18+ humour, politics and famous people. Nobody looks first. Nothing reads `auto_publish` any more |
| `sticker_fit` | no row, so the default: on | Only pictures that are stickers are published |
| `screening` | `scan` **off** since 20 Dec | Copies and tiny or blank pictures are read too, copies last. Still refused: pictures taken down before, and a sticker that is already public |
| `moderation` | 3 | Three different people hide an item by reporting it |
| `packs` | public at 12, full at 15, `weekly` off | A pack goes public with 12 stickers and takes none after 15. `weekly` would also bring out packs of 6 or more every Sunday |
| `owner_packs` | on, 40 a day | The owner's uploads go public by themselves after the safety checks; 40 pictures a day are read |
| `metadata` | on, 100 a day, `backfill` on; `confirm` on since 30 Dec, `confirm_per_day` 10 | A second AI adds search words, film and song to pictures the first one has read. `backfill`: those that became stickers go first |
| `embeddings` | on, 200 a day, doubles from 0.93 | Compares captions by meaning. One almost the same as a public one in its category is refused; 1 means identical |
| `editor` | GPT writes the captions, the factory waits 120 minutes for it | After that the factory writes the line itself |
| `harvest` | on, Imgflip, Openverse and Wikimedia, 60 a day | The factory's own search. Stock photos are off in the code (`stock`), so it brings Imgflip's meme templates and Wikimedia's clips |
| `collect` | on; Pinterest, Reddit, Imgflip and Flickr; 100 a day | The factory writes orders into `collection_queue`. Nobody fetches them yet (88 waiting) |
| `film` | details on, film packs off | Film, line, song and reaction are stored with a sticker. No pack is made of one film |
| `cloud_backup` | off | Nobody can keep a copy of their stickers online yet |

## Changed by hand
- **Search words:** on 30 Dec 118 names of people (srk, rowan atkinson, ...) were taken out of the `tags` of 105 public stickers, with the owner's yes. Reason and old words are in
  each row: `quality_signals.names_removed`, which the public cannot read. Kept on purpose: "john wick", "ant-man", "drake".
- **Sign-in:** Supabase sends people back to the Pages admin; the Vercel admin and `localhost:5173` are allowed too. Signing in without a name is on (the
  app needs it). Sign-in emails go through the owner's Gmail script since 23 Dec ([GMAIL_SENDER.md](GMAIL_SENDER.md)).
- **Admins:** a person signs in once, then their user id goes into `public.admins` ([how](../admin/README.md)).
- **Topics:** a topic with `enabled = false` is neither collected nor imported. Seven are off: travel, food, nature, architecture, art and two for animals.
- **Collecting:** the collector's own table `collection_jobs` holds two daily jobs, 09:00 and 10:45 Indian time, 20 pictures each.

## How to undo
- **The removed names:** for stickers whose `quality_signals` has `names_removed`, set `tags` back to its `tags_before` and drop that key. Rehearsed on live: every row came back the same.
- **The short check** (`metadata.confirm`, switched on 30 Dec with the owner's yes): set `confirm` to false in the row `metadata`. Stickers already made stay public.
- **Removing from a public pack and channels** (`20261229000001` to `3`, live 30 Dec): drop the triggers `keep_pack_item_removal`, `pack_guard_moderation` and
  `owner_item_editorial_channel`, and put the view `discover_creators` back as an older migration defines it. Leave the two tables: they hold what admins decided.
| What | How |
|---|---|
| A hidden sticker or pack | Restore in the admin. `hidden_reason` says why: `reports`, `not_a_sticker:...`, `safety:...`, or `replaced:...`, when a newer version is public |
| A rejected picture that was only parked | Set `status` back to `screened`. Never one that a safety rule or a takedown refused |
| On 25 Dec: search words corrected, and 2,335 pictures read by Claude (`metadata.by`) | What was there before is on the owner's PC only, in `stickerlyv2/backend/worker/out/`: `sticker-words-*.json` and `tagging-2026-12-25/` |
| A takedown | Not at all, on purpose |

## Learned the hard way
- Before changing many rows: count them first, change them in one transaction, write the reason into the row, look again afterwards.
- `migrate.py` applies every waiting file; one can't be left out. A change made in Supabase's SQL page is on no list: look at the table itself.
- Never put `security_barrier` on `discover_stickers` or `discover_packs`: a search went from under 0.1 to 25 seconds. `public-access.test.mjs` guards it.
- Leave the five small helper functions without a fixed `search_path`. Supabase's adviser complains, but fixing it can make search slow.
- Pictures sent back to the queue can go public without anybody looking: on 9 Dec, 18 did that were no stickers. Filter first.
- Protection against leaked passwords needs Supabase's paid plan. Nobody uses a password here; sign-in is by code.
