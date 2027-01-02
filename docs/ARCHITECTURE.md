# How it all fits together

Today no service calls another one. They all meet in one database. What passes there is written down in the folder
`contracts/`, which belongs to the database service. How a service works inside stands on its own page.

For the optional private Drive store for reference images and the staged rollout, see [REFERENCE_STORAGE_PLAN.md](REFERENCE_STORAGE_PLAN.md).

```mermaid
flowchart LR
  pinterest([Pinterest]) --> collector[Collector]
  free([Imgflip, Wikimedia]) --> factory[Factory]
  collector -->|pictures| db[(Database and files)]
  db <-->|pictures, stickers, packs| factory
  db <-->|captions, news topics| editor[GPT editor]
  admin[Admin] <-->|uploads, settings, reports| db
  db <-->|catalogue, uploads, reports| app[App]
  db <-->|catalogue, reports| site[Website]
  site -.->|opens a pack| app
  app --> whatsapp([WhatsApp])
```

## Who does what
| Part | Runs on | Its key | Does |
| --- | --- | --- | --- |
| [Collector](status/collector.md) (HandNavigate) | The owner's Oracle server | Server key, database password | Saves pictures from Pinterest |
| [Factory](../backend/worker/README.md) | GitHub, several times a day | Server key | Makes the stickers and packs |
| [GPT editor](GPT_EDITOR.md) | The same Oracle server | Server key, the owner's ChatGPT login | Finds news topics, writes captions, reviews the day's stickers |
| [Database](LIVE_DATA.md) | Supabase | | Holds rows and files, and decides who may do what |
| [`intake`](../backend/supabase/functions/intake/README.md) | Nowhere yet: built, not live | A token of its own | Is to take in the collector's pictures, so that the collector needs no server key |
| [App](../app/ARCHITECTURE.md) | The phone | Public key | The person's own library, Discover, sending |
| [Website](status/site.md), [admin](../admin/README.md) | Vercel from their service repos. The older GitHub Pages URLs still serve | Public key and the admin's sign-in | Shows the catalogue and the owner's controls |

## From the web to a WhatsApp chat
1. **Collect.** Twice a day the collector saves 20 pictures of one Pinterest topic: a row in `collected_images`, the
   file in the private bucket `handnavigate-images`.
2. **Bring in.** The factory wakes up on GitHub and goes through its steps. `library` copies new pictures into its own
   queue, `source_images`, and their files into the private bucket `sources`. Switched-off topics and pictures taken
   down before stay out. `harvest` adds meme templates from Imgflip and short clips from Wikimedia.
3. **Sort.** `prescreen` stops unreadable and taken-down pictures and puts the most promising ones first.
4. **Read.** `analyze` has an AI (Groq) look at each picture and writes down what is in it. Its free limit sets the pace
   of everything: about 46 pictures a day (Dec 2026). `metadata` adds search words, film and song, and a second safety
   answer that can only make things stricter.
5. **Check the rules.** `create` holds that reading against the [content rules](CONTENT_POLICY.md). A picture that
   breaks one ends here. So does one that is no sticker: a text post, a comic strip, a stock photo.
6. **Make.** The sticker is the picture as it is, with a caption, cut out, or moving from a clip. For a caption the
   factory asks the GPT editor through the database, waits up to two hours, and then writes one itself.
7. **Check again and publish.** The finished sticker and its words go through the content rules once more. If they pass,
   it is public at once, its file in the public bucket `stickers`. Nobody looks at it first.
8. **Pack.** `compose` sorts stickers into packs by theme. A pack goes public with 12 and is full at 15.
9. **Find.** App and website read the public views and functions listed in `contracts/catalogue.json`, and nothing else.
   A sticker somebody saves is copied to the phone and works without internet.
10. **Send.** The StickerDock keyboard puts it into the chat. Or the person adds a pack to WhatsApp and confirms there.

## Three other ways in
- **Single pictures and clips** the owner drops on the admin's Pictures page go into `source_images`, like collected pictures, and go on with step 3.
- **The owner's packs** go from the admin's Upload page into the bucket `sources`. `owner_intake.py` lets the AI read
  every sticker and holds it against the same content rules. It is then published exactly as uploaded, or refused with a
  reason. The pack goes public if at least 3 passed.
- **People's stickers** go from the app into the private bucket `submissions`. `creator_intake.py` puts them into
  `source_images`, ahead of the collected pictures, and they go on with step 3, but skip `metadata`: a person's upload never goes to Gemini or Cloudflare. They are published as sent, under a
  made-up name, or not at all.

## Once something is public
- **Reports:** three different people hide an item by reporting it. In the admin the owner brings it back or takes it
  down.
- **Takedown** is final. The fingerprints of the sticker and its picture are kept, so neither comes in again. Taking
  down a pack leaves its stickers public.
- **Use:** saves, WhatsApp adds and shares are counted without saying who, and help to decide the order in Discover.
- If traffic outgrows Supabase's free plan, the stickers can move to Cloudflare R2, which does not charge for downloads.

What works and what is open: [STATUS.md](STATUS.md). Keys: [KEYS.md](KEYS.md). When something stops:
[OPERATIONS_AND_RELIABILITY.md](OPERATIONS_AND_RELIABILITY.md).
