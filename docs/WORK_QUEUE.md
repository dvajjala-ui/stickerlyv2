# Work queue

What comes next across all services, and what waits for the owner. What is open inside one service is on its page: [STATUS.md](STATUS.md).

## Next, in this order
| | What | Waits for |
|---|---|---|
| 1 | Apply the waiting database changes, the report fix first | Item 18 |
| 2 | Update the collector on the server, then delete the double pictures | Items 2 and 10 |
| 3 | Find or make the Android signing key, so that every release updates the one before | [KEYS.md](KEYS.md) |
| 4 | Look at the new screens and at everything since 23 Dec on the phone ([status/app.md](status/app.md)) | The phone |
| 5 | Better stickers: cut-outs, the judge, GPT ([status/factory.md](status/factory.md)) | Items 3 and 5 |
| 6 | Switch the services over to their own repositories, one at a time ([SERVICE_SPLIT_PLAN.md](SERVICE_SPLIT_PLAN.md)) | Item 21 |

## Needs the owner
Numbers stay the same; finished ones are gone.

0. **First:** delete the blocked pictures in list 1 of the review of 25 Dec (`backend/worker/out/tagging-2026-12-25/REVIEW.md`, this PC
   only). Permanent, so it needs your yes.
2. The server's key file `handnavigate_oracle_20261105` in `C:\Users\dvajj\.ssh`. The server itself is running.
3. `JUDGE_API_KEY`; Workers AI permission on the Cloudflare token; Gemini terms.
4. Editorial account, a free test project at Supabase, CAPTCHA, Sticker.ly terms (import by link), Apple Developer account.
5. Approve the cut-out samples; confirm the 5 stickers hidden for content.
6. Switches: weekly packs (`packs.weekly`: 16 draft packs hold 6 or more stickers and would go public; 204 of 444 live stickers are
   in no public pack, 25 Dec), cloud backup, AI restyle, trending AI.
8. Stickers that joke with a faith and were collected as found: `bb5f5e5d` (cat, "Allah se daro beta"), `3a9a4150`
   ("Bahub-Ali"). Keep or hide?
9. Weak old stickers: blank meme templates with empty white panels (`90c63c91`, `4cb47cb5`, `21840aa9`, `46729562`) and one
   with its words cut off (`440765e9`, "Time nhi h"). None like the templates has been made since 10 Dec. Hide them?
10. Storage is over the free 1 GB. Deleting the second copy of the collector's pictures frees 303 MB; the same pictures stay in
    `sources` (`backend/worker/tools/collector_copies.py --apply`). Update the collector on the server first (needs item 2).
11. Faster reading, **built and switched off** (`metadata.confirm`): 872 of 1,172 waiting pictures already have a full reading by Claude and
    would need only a short safety check, up to 100 a day. 215 photos of real children keep the full reading (46 a day); 85 are known to be
    unsafe and are refused. It sends those 872 to Gemini's free tier, which may use them to improve Google's products; the worker sends it the
    other collected pictures already. The check has not run on the real model yet: its key is only in GitHub. Start with 10 a day?
13. Two live stickers show another app's buttons: `98d4dd38` (mute icon; also a boy without a shirt) and `bd78c98d` ("Search image").
    Hide them?
14. Seven live stickers the safety check reports but that look harmless: a raised middle finger (`eb07a6f8`, in general; `e6dfa9c8`,
    `8b05fffa`), a man on fire (`6628fee1`), "me watching my food in the microwave" (`3ae33945`), and SpongeBob (`4abeb2a5`) and
    Winnie the Pooh (`f3f92688`) with flirty captions in 18+. Keep or hide? `eb07a6f8` may belong in 18+.
15. Four stickers were hidden for safety on 25 Dec: `75546707`, `b59613c1`, `0feb51d7`, `bdbe881f`. Restore any in the admin if you disagree.
17. `terms.html`, `privacy.html` and `support.html` still say to report "in the app". The website has its own Report button now. May the
    text say so? An address for takedown requests is missing too.
18. **Apply the waiting database changes** (`python backend/supabase/migrate.py`, first with `--dry-run`; it applies all of them together and
    needs the database settings in `.env`). Important: until `20261231000001` is applied, a second, worse report on the same item is dropped.
    Also waiting: less hiding from one address and the admin id closed to creators (`…000002`), takedown files (`…000003`, run the count at its
    top first), pack removal and named channels, the public key reading only the catalogue (`20261225000002`) and Hindi search (`20261225000003`).
    All are tested on a local database only ([status/database.md](status/database.md)).
20. "Scan collected images" in the admin (Settings, Collection filters) is off since 20 Dec, so copies, tiny or blank pictures and clips
    that do not move are no longer refused. 45 exact copies came in that way, and some pictures are live twice. Copies are now read last, but
    they still become stickers in the end. Switch it back on? Takedowns and the safety rules work either way.
21. **Make the six private repositories public** (asked for on 25 Dec), and make `stickerdock-main` on GitHub. Both are one click each on GitHub, by you.
22. The five points under "Fix now" in [KEYS.md](KEYS.md).
23. 29 files with other people's videos as text and raw notes (`docs/research/app-breakdowns/`, `docs/research/notes/2026-12-09/`). Finished pages exist for both. Delete them?
24. Four uploaded files failed only because they hold a single frame (fixed 25 Dec): `6b1f4880` (a cartoon man) could go back in the queue;
    `a592fce3` and `32e2f843` show a real small child and `269cbba4` is a disturbing medical photo. Put only the first one back?
25. **Sound stickers** (branch `sound-stickers` in `stickerdock-app`): record the ten lines of "Chai Bolta Hai 10" in the app "Sound test" on your phone, for the pilot pack. And may
    `privacy.html` say: "The microphone is used only when you record a sound for a sticker"? Today it says there is no access.
26. **Credit:** `contracts/RULES.md` says a sticker with a source shows it. Since 1 Jan the app shows no source. Pictures under a "credit required"
    licence (many on Wikimedia and Openverse) need it. Change the rule and stop using such pictures, or show the credit somewhere in the app?
27. **A removed sticker should also vanish from people's phones.** A first try is on branch `fix/saved-discover-credit-takedown` in `stickerdock-app`
    (`c2d910e`). Not merged: it has faults and no server part. Build it properly (takedown part only)?
28. **Back up the live database once** (`python tools/db-backup/db_backup.py save <private folder>`), then try one restore on a free test project.
29. Open Pictures, Stickers and Packs in the admin and press Next once: the new paging has only been tested on this PC.
30. In each public repository on GitHub: Settings, Actions, ask for approval before runs from all outside contributors.
