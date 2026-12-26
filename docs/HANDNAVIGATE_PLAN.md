# How the collector gets its orders

HandNavigate (`handNavigation`) and StickerDock share one Supabase project. The collector writes verified pictures into `collected_images` and the private store
`handnavigate-images`; the factory's `library` step copies them into its own queue and checks them again.

**Today** the collector's server runs two fixed jobs a day (`collection_jobs`): 20 pictures each, from Pinterest, on a random topic that has been proven on the server
(`collection_topics.pinterest_verified`). A new topic is proven with `tools/earn-sticker-topics.sh`: one signed-in batch of 20 pictures.

**Missing:** the factory writes what it would like into `collection_queue` (day's trends, the owner's topics, words that made good stickers), and nobody fetches it.

## The design: the collector asks, nobody calls it
- The collector runs behind a closed door: no open port, no tunnel. So it asks every 15 seconds whether there is work, and reports back.
- **Database:** `claim_collection_job` gives out the oldest job whose source the collector knows. When a collector is silent for 15 minutes, its job is offered again. The collector
  keeps its copy under the job's number, so it carries on instead of starting over. `report_collection_job` stores progress and says when to stop.
- **On the way:** the backend's `intake` answers `claim` and `report` with the same token as for pictures. HandNavigate's `QueueBridge` sends exactly that.
- **What gets ordered:** up to `settings.collect.daily_images` a day, in jobs of 25. First the owner's topics, then today's trends, then evergreen words. Nothing twice within
  3 days, no protected people, no explicit words.

## To switch it on
1. `intake` goes live with `INTAKE_TOKEN` (owner's yes).
2. On the server: the address and token of `intake` in the collector's `.env`, and `HANDNAVIGATE_CLOUD_QUEUE=1`.
3. One order of 25 pictures from end to end: order, collect, take in, make, Discover.
4. Watch seven days: counts, copies, sign-in questions, failures. Only then more than 40 a day.

## Decided, and why
- **Use HandNavigate, don't rebuild it.** It already solves the hard parts: signed-in browsers, handing a question to a person, daily limits, jobs that go on after a stop.
- **A sign-in question needs a person.** It is never answered automatically.
- **A download is not a licence.** Pinterest and Reddit restrict reuse. Discover shows the source and takes things down on request (owner's decision). Imgflip, Openverse and
  Wikimedia are safer.
- **More pictures than the factory can read help nobody:** it reads about 46 a day.
