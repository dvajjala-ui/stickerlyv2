# Work queue: everything the owner asked for, 23-24 Dec 2026

The one list to work from. States: DONE, DOING, NEXT, OWNER (needs the owner). Evidence is in STATUS.md and WORKLOG.md.

## Doing now
| Asked for | State |
|---|---|
| Discover improved in the style of Instagram Explore | DONE, on the S24. Holding a sticker opens a quick look; Send is its first row |
| Home livelier, like Sticker.ly: good icons, moving stickers | DONE, on the S24 |
| ZIP import takes moving Telegram files, see-through ones too | DONE, checked on the S24 |
| Better image making and filtering: twins, checkerboards, stamps, wasted readings | DONE in code, runs with the next live run |
| Telegram packs from Chrome into the app | 250 stickers in 18 packs uploaded, waiting for the safety reading. Real children who are strangers, private couples and sexual packs are left out (CONTENT_POLICY.md) |
| "Couple Goals" and reaction stickers | UPLOADED, from film couples, drawn couples, animals and cartoons |
| UX study of Instagram, Sticker.ly, Stiktl and others on the phone | DONE: `docs/research/ux-study-2026-12-24.md` |

## Next
| Asked for | State |
|---|---|
| Split the services so each can be changed alone | REPOSITORIES MADE (six new private ones and HandNavigate, each tested alone); this one is still live (`docs/SERVICE_SPLIT_PLAN.md`). OWNER: apply migration `20261225000002`, which closes a gap (the public key can read how a sticker was made), and choose which repositories become public |
| Check the new screens, imports and 23 Dec features on the phone | NEXT, needs the build |
| Easier admin, checked on the live site while signed in | Every page opened live; two layout faults fixed |
| Emails: read a code in Gmail and sign in with it | PARTLY: sender is live, a full sign-in is unproven |
| Better metadata and models | PARTLY: the Groq daily token limit is the brake |
| Captioned cut-outs remade on a machine with rembg | The scheduled worker does it, three wait |
| Keep working, restart after a usage limit, phone awake | Hourly restart runs while this session is open |

## Done in these two days
Latest pull; exact filters; pack review; anonymous uploads; several users uploading from the phone; own Gmail sender;
migrations up to 20261224000005 live; Discover and Home told apart; swipe between stickers; reactions without words;
clips without player controls or bars; 48 live stickers remade and 12 hidden; 18+ word fixes; Telegram link import
(code); release, admin and site builds.

## Needs the owner
0. **First:** delete the blocked pictures in list 1 of the review of 25 Dec (`backend/worker/out/tagging-2026-12-25/REVIEW.md`, this PC
   only). Permanent, so it needs your yes.
1. Telegram bot token from @BotFather as the Supabase secret `TELEGRAM_BOT_TOKEN` (functions/telegram-pack/README.md).
2. The VPS key `handnavigate_oracle_20261105` in `C:\Users\dvajj\.ssh`. The server itself is running.
3. `JUDGE_API_KEY`; Workers AI permission on the Cloudflare token; Gemini terms.
4. Editorial account, staging project, CAPTCHA, Sticker.ly terms (import by link), Apple Developer account.
5. Approve the cut-out samples; confirm the 5 stickers hidden for content.
6. Switches: weekly packs (`packs.weekly`: 16 draft packs hold 6 or more stickers and would go public; 204 of 444 live stickers are
   in no public pack, 25 Dec), cloud backup, AI restyle, trending AI.
7. TODO 21 says owners never upload; bulk upload has replaced it. Confirm, then delete TODO 21.
8. Stickers that joke with a faith and were collected as found: `bb5f5e5d` (cat, "Allah se daro beta"), `3a9a4150`
   ("Bahub-Ali"). Keep or hide?
9. Weak old stickers: blank meme templates with empty white panels (`90c63c91`, `4cb47cb5`, `21840aa9`, `46729562`) and one
   with its words cut off (`440765e9`, "Time nhi h"). None like the templates has been made since 10 Dec. Hide them?
10. Storage is over the free 1 GB. Deleting the second copy of HandNavigate's pictures frees 303 MB; the same pictures stay in
    `sources` (`backend/worker/tools/collector_copies.py --apply`). Update HandNavigate on the server first (needs item 2).
11. Faster reading, **built and switched off** (`metadata.confirm`): 872 of 1,172 waiting pictures already have a full reading by Claude and
    would need only a short safety check, up to 100 a day. 215 photos of real children keep the full reading (46 a day); 85 are known to be
    unsafe and are refused. It sends those 872 to Gemini's free tier, which may use them to improve Google's products; the worker sends it the
    other collected pictures already. The check has not run on the real model yet: its key is only in GitHub. Start with 10 a day?
12. DONE 25 Dec: the wrong words of 28 live stickers are corrected (`backend/worker/tools/sticker_words.py`).
13. Two live stickers show another app's buttons: `98d4dd38` (mute icon; also a boy without a shirt) and `bd78c98d` ("Search image").
    Hide them?
14. Seven live stickers the safety check reports but that look harmless: a raised middle finger (`eb07a6f8`, in general; `e6dfa9c8`,
    `8b05fffa`), a man on fire (`6628fee1`), "me watching my food in the microwave" (`3ae33945`), and SpongeBob (`4abeb2a5`) and
    Winnie the Pooh (`f3f92688`) with flirty captions in 18+. Keep or hide? `eb07a6f8` may belong in 18+.
15. Four stickers were hidden for safety on 25 Dec: `75546707`, `b59613c1`, `0feb51d7`, `bdbe881f`. Restore any in the admin if you disagree.
16. Correct one more live sticker, `0064fb68`, whose stored words are a misread channel stamp ("STJLICKERS")?
17. `terms.html`, `privacy.html` and `support.html` still say to report "in the app". The website has its own Report button now. May the
    text say so?
18. **Apply the waiting database changes** (`python backend/supabase/migrate.py`), all three together: search in Hindi letters
    (`20261225000003`), the public key reads only the catalogue (`20261225000002`), Telegram requests (`20261225000001`). All tested on a local
    database. Undoing the search is written at the top of its file.
19. Take swear words out of the search words of 25 live stickers ("wtf", "chutiya", "pussy" and the like; the pictures and captions stay),
    and correct item 16 with the same command: `python tools/sticker_words.py --env ../../.env --status published --apply` in
    `backend/worker`. Without `--apply` it only lists the changes. It saves the old words first. New stickers are clean.
18. **Apply the waiting database changes** (`python backend/supabase/migrate.py`), all three together: search in Hindi letters
    (`20261225000003`), the public key reads only the catalogue (`20261225000002`), Telegram requests (`20261225000001`). All tested on a local
    database. Undoing the search is written at the top of its file.
19. Three general stickers have a swear word among their search words, though not in the picture or its caption: `b51e540e` and
    `17fd5184` ("chutiya"), `697c765e` ("bakchod"). Take the word out?
