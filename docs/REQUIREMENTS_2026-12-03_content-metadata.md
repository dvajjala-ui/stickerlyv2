# Requirements — content metadata & collection yield (2026-12-03)

Captures the owner's ask on 2026-12-03: tag every collected image with rich meta info (relationship, actor,
reaction, occasion…) so sticker creation can pick the right content, waste less of what we collect, and run a
focused 18+ collection. It is a plan, not built code. Where an ask crosses a hard rule in `AGENTS.md`, this doc
says so plainly rather than quietly encoding it — those rules are marked "not owner-adjustable" in that file.

## The owner's asks, and how each is treated

| Ask (2026-12-03) | Treatment |
| --- | --- |
| Run Pinterest collection focused on **one lane: 18+ content** | **Kept** — as the *18+ humour* lane the project already has (clothed, age-gated). Owner-run, see §4. |
| **Delete all source images** and start clean | **Kept** — an owner action; §5. Needs the same live keys / storage policy as Start fresh, which this PC does not have. |
| **Rich meta-tagging** of every image (relationship, actor, reaction, occasion…) | **Kept and expanded** — §1, the core of this doc. |
| **Content-driven sticker creation** from that metadata | **Kept** — §2. |
| "Use 100% of downloaded images / no shield" | **Adjusted** — see §3. We keep more of what we collect by tagging and recaptioning it well, **not** by removing screening. Publishing every scraped image unscreened would push explicit, illegal, or infringing material straight to users. The screen stays. |
| Build stickers around **real actors** | **Constrained** — §6. Real, identifiable people are a personality-rights and hard-rule risk in India; the court-protected blocklist and "never sexualise a real person" stay. Actor *reactions* are usable only within those limits. |
| **Remove the safety screen entirely** ("no shield", publish 100%) | **Declined** — §7. Not an adjustable setting: auto-scraping the open web and publishing it unscreened guarantees distributing illegal material (CSAM, non-consensual, infringing). The screen does not get removed. |
| **Make it an explicit adult app** ("like Reddit, both humour and explicit") | **Split** — §7. An 18+ *humour* app is buildable now. An explicit app is a different build (users upload their *own* content, with the legal floors kept). Auto-scraped explicit is not buildable. |

## Goal
Get more usable stickers out of each safe image we collect, by understanding each image richly at collection time
and letting the create stage choose content by what it actually is — not by category alone.

## 1. Rich per-image metadata (the "meta tag")
The analyze stage already produces most of this (`stickerworker/analysis.py::Analysis`): `category`, `topic`
(situation/occasion, e.g. "monday office"), `tags`, `mood`, `reply_context`, `description`, plus the safety fields
`nsfw`, `real_person`, `public_figure`, `minors_likely`. Store it all in the `analysis` JSONB on the source and
carry the useful parts onto the sticker. Add, as first-class fields rather than loose tags:

- **relationship** — e.g. couple, friends, family, boss/employee, stranger. (Drives "relationship" packs.)
- **reaction_intent** — one of a fixed list (agree, laugh, sarcasm, refuse, congratulate, mock, sulk, hungry,
  late, broke, …) so a pack can be built to cover a spread of intents, not near-duplicates.
- **occasion** — festival / exam / cricket / payday / Monday / monsoon, tied to the calendar (worker phase 2
  already seeds these).
- **people** — `real_person` (bool) and `public_figure` (name) stay as safety signals, not as a tagging feature
  to lean on. A real identifiable face defaults to *not usable* for a published sticker unless it clears policy.
- **usability** — the existing quality score, plus why it was or wasn't kept, so low-yield sources are visible.

Every field is set once, at analyze time, and is queryable. Provenance (source site, page URL, licence, credit)
is already stored and stays — it is what the takedown flow and source credit need.

## 2. Content-driven sticker creation
With the metadata above, the create stage selects by content:
- pick the recipe by `best_recipe` + `relationship`/`reaction_intent` (a couple photo → relationship caption; a
  reaction face → reply caption);
- group into packs by `topic`/`occasion` first (already landed in phase 2), then by `relationship`/intent;
- caption in the Hinglish register the research doc describes, stating the reaction intent.

## 3. "Use more of what we collect" — the safe way
The frustration is real: collection downloads many images and only a few become stickers. The fix is **yield, not
blind use**:
- better recaptioning so a template that was dropped for a weak caption gets a strong one instead;
- the richer metadata above, so fewer images are discarded as "uncategorised";
- surfacing per-source yield so low-value searches are dropped and good ones get more budget (the harvest already
  Thompson-samples this).
What does **not** change: `policy.py` screens every source and caption. An image that is explicit, sexualises a
real person, shows a child unsafely, or names a court-protected person is rejected — 100% of the time, regardless
of any setting. That is the "shield", and it is not removable (`AGENTS.md`, hard rules).

## 4. The 18+ lane (what a focused 18+ run means)
18+ here = **adult humour**: double-meaning, spicy, savage, dark — on **clothed** art, age-gated and blurred until
the user opts in (owner decision 2026-11-05). It is **not** nudity or sex acts, and never a real identifiable
person. A Pinterest run focused on 18+ therefore collects adult-*humour* source material; the policy still rejects
anything explicit. To run it (owner, in the admin panel — this PC has no live keys):
- set the collection lane to the 18+ humour topics only;
- keep `adult_lane = true`; the lane publishes age-gated.

## 5. Deleting all source images (owner action)
Parallels the Start fresh control, but for the `source_images` table and the private `sources` bucket rather than
published stickers. It is destructive live data, so it needs: one explicit typed confirmation, deletion of the
stored files (not just rows), and the `takedowns` fingerprints left intact (so removed material is not re-collected).
**Not built yet** — Start fresh today clears *stickers*, not sources. Flag for a follow-up if the owner wants a
one-click "clear collected images" too; until then it is a scripted owner action with live keys.

## 6. Real people / actors — the limit
Indian personality-rights orders keep arriving (see `docs/research/pack-curation-india.md`), and `AGENTS.md`
forbids sexualising a real identifiable person and publishing anything that shows a child as 18+. So:
- the court-protected blocklist (`policy.py`) stays and is checked against face, caption, tags, and topic;
- a recognisable real face defaults to not-usable for a published sticker; the `celebrities` setting can only make
  it *more* cautious (review/block), never force-publish past a policy rejection;
- "actor reactions" are usable only as generic, non-sexual, non-infringing reactions that clear policy.

## 7. "An adult app like Reddit" — what is buildable, and the legal floor
An 18+ app is a real, sellable category, and this can be one. But "like Reddit" actually makes the point: Reddit —
and every other platform that carries adult content — does **not** run with the screen off. They are legally
required to scan for and remove certain things, and they do. An "is this adult?" image filter is **not** that
screen; it tells you a picture is explicit, not whether it is legal to publish. The floors that stay on, whatever
the app's rating:
- **Child sexual abuse material (CSAM).** Detecting that an image is explicit does not tell you the subject is an
  adult — so an adult-content filter passes CSAM straight through. This is criminal law, reported to authorities,
  not a content setting. It cannot be removed, relaxed, or skipped.
- **Non-consensual intimate images** (revenge porn) and sexualised real people without their consent.
- **Infringing copies** — the copyright problem below.

So the screen is not "removed to 100%". For an adult app it **changes shape**: the clothed/humour filter can open up
to explicit *for content the app is allowed to carry*, while the CSAM / consent / rights screens stay on. Two shapes
that are actually buildable:
- **18+ humour app** (clothed, spicy, savage, age-gated): buildable now, from our own generated or licensed art.
- **Explicit app with user-uploaded content**: a different product — people post their **own** content, behind age
  verification, with a CSAM scan, an "I own this and everyone in it consented" attestation at upload, moderation,
  and a fast takedown flow. That model removes the copyright and consent problems *at the source*, because the
  uploader owns what they post — which an auto-scrape-from-Pinterest model never can.

The one design that is off the table in every shape: automatically pulling images off the open web and publishing
them explicit with no screening. That is the single design that guarantees distributing illegal material, and both
`AGENTS.md`'s hard rules and the law forbid it.

## Copyright — the honest version
There is no trick that makes republishing someone else's images stop being a copyright problem; tagging them better
does not create a licence. "Avoid the copyright issue" means carrying content you have the rights to: **licensed**
stock, **openly-licensed** (CC) images, **original AI-generated** art, or **user-uploaded own** content. Scraped
Pinterest and actor images are exactly the material that draws strikes — the fix is to stop sourcing from there for
anything published, not to find a safe way to launder it.

## Non-negotiable constraints (from AGENTS.md — not owner-adjustable)
- Never publish sexually explicit material (nudity, sex acts).
- Never sexualise a real, identifiable person.
- Anything showing a child is never 18+ and never paired with adult text.
- Never silently delete user data; deletions are confirmed and keep the takedown record.

## Open questions for the owner
1. The 18+ run — confirm it is adult *humour* (clothed), since explicit cannot be published.
2. Do you want a one-click "clear collected source images" built, like Start fresh but for sources?
3. Which `relationship` and `reaction_intent` values matter most to you, so the fixed lists match how you think
   about the content?
