# Community moderation

Discover has no approval step (owner, 4 Dec 2026). A sticker goes public as soon as it passes the automatic checks,
and people's reports take bad ones down. The content rules stay the same.

## The flow
1. **Publish.** The factory publishes every sticker that passes its checks (below).
2. **Report.** Anyone can report a sticker or pack without an account, in the app or with the Report button on the
   website. Both call `report_content` with the public key.
3. **Auto-hide.** Once `auto_hide_reports` **different people** (default **3**) have open reports on a published
   item, a trigger sets `status = 'hidden'`, `hidden_reason = 'reports'` and `hidden_at`. Hidden is unpublished, not
   deleted: phones and the website only get what is `published`, and pack counts drop at once. The reports stay open.
4. **An admin decides,** under **Reports** (marked *auto-hidden*) or Stickers → *Hidden*:
   - **Restore** (`restore_hidden()`) publishes it again and dismisses its open reports, so it takes new ones to hide
     it. Publishing a hidden item in any other way dismisses them too.
   - **Take down** (`take_down()`) is final. A sticker's fingerprints are recorded, so it is never collected or
     published again. A pack is only marked; its stickers stay.

Migrations: `20261204000001_community_moderation.sql` and `20261209000001_three_reports_hide.sql`. Tests:
`backend/supabase/test/migrations.test.mjs` (`moderation: …`). The admin and the factory test their own side.

## The setting
Admin → Settings → Reports → **Hide after N reports** (row `moderation`, `{"auto_hide_reports": 3}`): 0 to 1000, and
0 switches hiding off. It counts from the next report.

## Who counts as a different person
Reports carry no account. `reports.reporter` is `sha256(secret salt | item id | who)`; who is a signed-in caller's
user id, otherwise the internet address the gateway passes on. The address is never stored; the salt is in
`moderation_secret`, closed to the API. The same person gets another hash on every item, so reports can't be linked.
A report with no identity counts on its own. After about 50 reports on one item in an hour, more are ignored.
- People behind one phone network can share an address and count as one: slower to hide, never faster.
- Someone who changes networks can count more than once; Restore puts that right. The app's sign-in without a name
  would give each phone one fixed id, but reports don't use it.

## Checks before a sticker goes public
None of them asks a person.
- The "never publish" rules in [CONTENT_POLICY.md](CONTENT_POLICY.md). Nobody can switch them off.
- Takedown fingerprints, copies of a sticker that is already live, WhatsApp's file limits, the daily limits.
- A caption the safety check could not read is not used; the picture waits and is tried again.
- Switches in the admin's Settings: Collection filters, What makes a good sticker, Categories (animals are off).
- The sticker judge keeps back what it would not send to a friend. It needs a key and has never run (25 Dec 2026).
- The quality score is only recorded. It never holds a sticker back.

## Address for takedown requests
`TAKEDOWN_EMAIL` in the website's `contact.js`. While it is empty, the terms, privacy and support pages show no
address and point to the Report button in the app. The website's own Report buttons work without it.

## Why an item is hidden
Restore works for every reason.

| `hidden_reason` | Means |
|---|---|
| `reports` | Enough different people reported it |
| `not_a_sticker:<why>` | "Is it a sticker?" would have kept it back; done for 70 live ones on 10 Dec 2026 |
| `safety:<rule>` | A second look found a content rule it breaks. Restore it only if that check was wrong |
| `replaced:<why>` | The factory made it again and put the new one in its place |
