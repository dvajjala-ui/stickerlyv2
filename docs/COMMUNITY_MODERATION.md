# Community moderation (2026-12-04)

Owner decision: Discover is community-moderated instead of approval-gated. Generated stickers publish straight away
(after the safety screen, which never changes), and reports from users take bad ones down.

## The flow
1. **Publish.** The worker publishes every sticker that passes `policy.py` (hands-off is the default; see below).
2. **Report.** Anyone files a report from the app (`report_content` RPC, anon key) or the web pack sheet.
3. **Auto-hide.** When open reports on a published sticker or pack come from `auto_hide_reports` **distinct
   reporters** (default **5**), a trigger sets it to `status = 'hidden'`, `hidden_reason = 'reports'`, `hidden_at`.
   Hidden is unpublished, not deleted: every `discover_*` view/RPC, `search_stickers` and the anon RLS policy only
   serve `published`, and pack counts drop at once. The reports stay open for the admin.
4. **Admin decides** (admin → **Reports**, items marked *auto-hidden*; or Stickers → *Hidden*):
   - **Restore** → `restore_hidden()` republishes it and dismisses those reports, so it takes fresh reports to
     hide it again. (Republishing a hidden item any other way also dismisses its open reports.)
   - **Take down** → the existing `take_down()`: fingerprint recorded, never collected or published again.

Migration: `backend/supabase/migrations/20261204000001_community_moderation.sql`. Tests:
`backend/supabase/test/migrations.test.mjs` (`moderation: …`), `admin/src/api/moderation.test.ts`,
`backend/worker/tests/test_packs.py` (hidden packs are frozen for compose).

## Settings
`settings` row `moderation` = `{"auto_hide_reports": 5}`. `0` switches auto-hide off; values are clamped to
0–1000. There is no admin form field for it yet; change it in the Supabase table editor or with
`update public.settings set value = '{"auto_hide_reports": 3}' where key = 'moderation';`.

## Who counts as a "distinct reporter"
Reports carry no account (the app uses the anon key). `reports.reporter` is
`sha256(secret salt | target id | uid or client IP)`: the signed-in user id if there is one, otherwise the client
IP forwarded by the API gateway. The raw IP is never stored, the hash is useless without the salt (in
`moderation_secret`, unreadable through the API), and the same person gets a different hash on every item, so
reports can't be linked across items. Rows with no identity count once each. Limits, stated plainly:
- People behind one carrier NAT share an IP and count as one reporter (slower to hide, never faster).
- Someone who changes networks can count more than once; the admin restore is the backstop. Supabase anonymous
  sign-ins in the app would give a stable per-install id (`auth.uid()`) without any schema change.

## Automatic gates that remain (none is an approval step)
- `policy.py` hard rules, unchanged and not adjustable: explicit material, slurs/hate, graphic violence, protected
  people, sexualised real people, children in adult content, adult lane switch.
- Caption safety judge: if it can't run, the caption variant waits as a draft (`caption_not_judged`).
- Clips analysed from the poster frame only wait in private review (`clip_review_required`); full-filmstrip clips
  publish (`clip_review: auto`).
- Takedown fingerprints, pre-screen rejects (tiny/blank/duplicate), WhatsApp file limits, animals off, daily budgets.
- Owner review knobs, all off by default: `auto_publish` true, `min_quality` 0 (a missing value now also means 0,
  it used to fall back to 6), quality gate off, celebrities `publish`, no review-only sites.

## Takedown email
Set it in **`site/contact.js`** (`const TAKEDOWN_EMAIL = "";`). It feeds the contact spots on `terms.html`,
`privacy.html` and `support.html` and the Report link of the web pack sheet. While it is empty no address is shown
and every spot tells people to use the Report button in the app.

## Hidden for quality (10 Dec 2026)
`hidden` is also used when the owner hides stickers for quality. On 10 Dec 2026 the 70 live stickers that the
worker's "is it a sticker?" check would have kept back were hidden in one go, with
`hidden_reason = 'not_a_sticker:<why>'` (`model_skip`, `too_much_text`, `stock_photo`). Nobody reported them and
they have no reports to dismiss. The admin's Stickers → *Hidden* filter shows the reason on each one, and
**Restore** makes it live again exactly as for a sticker hidden by reports. Nothing was deleted.
