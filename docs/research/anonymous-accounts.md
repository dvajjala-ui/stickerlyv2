# Anonymous accounts: an id, a random name, and the logs Indian law still demands

**Status (9 Dec 2026):** asked by the owner on 9 Dec 2026 as TODO points 16 and 18(a): accounts only to upload stickers,
"everyone will be anonymous rather than real accounts so no one is traceable", "just id and a random name ... like
Reddit". Nothing is built and nothing beyond those lines is decided. Finding: Supabase's anonymous sign-in gives the
Reddit model on the free plan (a real user id with no email, phone or name), and the existing report flow covers most of
what Google Play and Apple ask of an upload path. "No one is traceable" can mean that no name, email or phone is ever
collected or shown; it cannot mean no logs, because the IT Rules, CERT-In's 2022 directions and, from 13 May 2027, the
DPDP Rules make the app keep registration data and logs for 180 days to a year. The identity survives a reinstall only
through Google's Block Store with the phone's backup on; a recovery code is the fallback. Under-18s are an owner
decision, set out as options with costs. Two findings reach past accounts (the February 2026 IT Rules amendment, the
DPDP timeline) and belong in other pages or STATUS.

## 1. Problem

The owner wants people to upload their own stickers to Discover under an account that is not a person: an opaque id and
a name the app picks, so that nobody, including us, can trace a sticker to someone. Three things make this hard. The
moment the app accepts uploads it is a user-generated-content app to both stores and an intermediary under India's IT
Rules, with duties that do not shrink for a small app. An account with no email or phone has no recovery path, so a
reinstall wipes the identity unless the app saves it somewhere that outlives the install. And an account that costs
nothing to create is the cheapest spam tool there is, so abuse control must come from something other than identity.
Under-18s are a separate set of options, because the DPDP Act calls everyone under 18 a child.

## 2. How it works today

The app has no user accounts. Nobody signs in on a phone; the only signed-in person is the admin, in the web admin
panel, through Supabase Auth with an email link or one-time code, never a password, recognised because their Auth user
id is in `public.admins` (`backend/supabase/migrations/20261105000001_core.sql`; `is_admin()` gates every admin policy).
Since 9 Dec 2026 that table holds the owner's one account, the open-admin demo policies are gone, and leaked-password
protection stays off because it needs the paid Pro plan (`docs/TODO.md`, point 0; points 16 and 18 record the ask and
say "not started; nothing is decided"). `docs/PRODUCT.md` lists accounts and community uploads under "Not in this
release".

Phones use the publishable anon key only, and two things already run without identity. Reports: anyone reports a sticker
or pack through the `report_content` RPC; the row records `sha256(secret salt | target id | uid or client IP)`, so the
raw IP is never stored and the same person gets a different key on every item (`docs/COMMUNITY_MODERATION.md`). A
sticker or pack is hidden once open reports come from **three distinct reporters**
(`20261209000001_three_reports_hide.sql`, down from the five set by `20261204000001_community_moderation.sql`). Hidden
is unpublished, not deleted; the admin restores or takes down, and a takedown stores sha256, pHash and source URL in
`takedowns` so the image is never collected or published again. The RPC ignores more than 50 reports an hour on one
target, and `reporter_key()` already prefers `auth.uid()` over the IP, which is why the moderation page says anonymous
sign-ins "would give a stable per-install id without any schema change". Use counts: a save, WhatsApp add or share calls
`count_sticker_use`; the server keeps a key hashed from the secret, the sticker, the caller's address and the day,
counts a caller once per sticker a day, stores no account, device id or address, and deletes rows older than 30 days
(`app/shared/src/commonMain/kotlin/app/stickerdock/discover/DiscoverClient.kt`, `countUse`;
`20261209000003_discover_trending.sql`). That is the one identity-free telemetry that exists, and the model for "no
tracking" here.

`docs/CONTENT_POLICY.md` sets a never-publish list that is not configurable (sexually explicit material, anything sexual
with a real identifiable person, anything with a child that is not wholesome, hate, protected people, defamation) and an
18+ lane of adult humour with clothed art, self-declared age-gated, blurred until opted in, never in the default feed;
orders in 3 hours, intimate imagery in 2; an "AI-generated" label on AI-made stickers. The public words promise the
opposite of accounts: the draft listing in `docs/PLAY_STORE_LAUNCH.md` says "No account, no sign-up, nothing to fill in"
and "no login, no tracking", its Data safety answer is "no account, no personal data collected by the app", and
`site/terms.html` and `site/privacy.html` say the same. `TAKEDOWN_EMAIL` in `site/contact.js` is empty and no grievance
officer is named anywhere. All of this needs new wording the day uploads exist.

## 3. What competitors and research say

### Only Reddit still posts under a generated name with no email on file

Reddit is the one large service that matches the owner's model: at sign-up a person can "choose a username or cycle
through the available options", and a support form mentions an option that "will be given a randomly selected username"
([Reddit Help,
sign-up](https://support.reddithelp.com/hc/en-us/articles/360060420092-How-do-I-sign-up-for-a-Reddit-account); snippets,
the pages returned 403, not verified). A finalized username "can't be changed in any way" and is never reused ([Reddit
Help, username](https://support.reddithelp.com/hc/en-us/articles/204579479-Can-I-change-my-username)); for a lost
password with no email on file Reddit offers a help article, not a mechanism ([Reddit Help, no
email](https://support.reddithelp.com/hc/en-us/articles/360043047152-How-do-I-log-in-to-Reddit-if-I-forgot-my-password-and-haven-t-set-up-an-email-address)).
Every other service anchors the uploader to something: Discord pairs a unique username with a free-form display name
over a numeric id that "stays the same" ([Discord, 2023-05-03](https://discord.com/blog/usernames)); Imgur has needed a
phone number or a Google or Facebook account since 2019-08-28 and keeps "only the hash" of the number ([Reclaim The
Net](https://reclaimthenet.org/imgur-phone-number-verification/); [archived Imgur
policy](https://archive.nes.science/nintendoage-forums/imgur.com/privacy.html)); Tenor needs a Google account, makes the
username permanent, holds uploads "up to 48 hours" and is rated 17+ ([Tenor
Help](https://support.google.com/tenor/answer/10455265?hl=en)); GIPHY needs a sign-in to upload
([GIPHY](https://support.giphy.com/hc/en-us/articles/360019977552-How-to-Upload)). Sticker.ly's iOS listing is rated 4+,
declares "User-Generated Content" and lists email, name, user id and device id as "Not Linked to You" ([App
Store](https://apps.apple.com/us/app/sticker-ly-sticker-maker/id1458740001)); its sign-in providers were not found. The
pattern everywhere is two names, an immutable handle and a changeable display name, over an id.

### Supabase anonymous sign-in is the Reddit model for free, with a cleanup trap

Anonymous sign-in creates a real `auth.users` row and an `authenticated`-role JWT carrying `is_anonymous: true`,
"without an email address, password, OAuth provider, or other PII"; such users "lose access to their account when they
sign out, clear browsing data, or use another device"; Kotlin has `signInAnonymously()`; Supabase never deletes them,
and its documented cleanup deletes by age alone, so ours must skip users who own uploads (own inference); the default is
**30 anonymous sign-ins an hour per IP**, with CAPTCHA or Turnstile advised in front ([Supabase, anonymous
sign-ins](https://supabase.com/docs/guides/auth/auth-anonymous); [rate
limits](https://supabase.com/docs/guides/auth/rate-limits)). Every policy for signed-in users applies to them too. The
access-control page uses the claim in a restrictive policy, `(select (auth.jwt()->>'is_anonymous')::boolean) is false`,
and warns that after linking the client "is still treated as anonymous until their session refreshes" ([Supabase, access
control](https://supabase.com/docs/guides/auth/auth-anonymous/access-control)). Conversion is `updateUser({ email })`
plus a link or 6-digit code; "Linking an identity makes the user permanent at once" ([Supabase,
convert](https://supabase.com/docs/guides/auth/auth-anonymous/convert)). The free plan has **50,000 MAU**, 500 MB
database, 1 GB storage and 500,000 edge-function calls, lists anonymous sign-ins on every plan, and pauses after a week
idle; Pro is paid ([Supabase pricing](https://supabase.com/pricing)). MAU counts "distinct users who sign in or refresh
their token", so anonymous users almost certainly count (inference, not verified) ([Supabase,
MAU](https://supabase.com/docs/guides/platform/manage-your-usage/monthly-active-users)). Passkeys entered beta on
2026-05-28, but "Anonymous users cannot register passkeys" and no Kotlin SDK is documented, so a passkey cannot be the
email-less recovery path ([Supabase, passkeys](https://supabase.com/docs/guides/auth/passkeys)).

### Block Store is the only documented same-phone reinstall path, and it needs backup on

Three Google-managed stores can carry an app secret with no user-visible identifier. **Block Store** holds up to 16 byte
arrays of 4 KB each; "If the user enables Backup services... Block Store data is persisted across an app uninstall and
reinstall"; end-to-end encryption needs Android 9+ and a screen lock; cloud backup needs `setShouldBackupToCloud(true)`
([Android, Block Store](https://developer.android.com/identity/block-store)). **Restore Credentials**, which Google now
recommends for new integrations, restores sessions "when users migrate to a new device, not across same-device
uninstalls and reinstalls" ([Android, Restore
Credentials](https://developer.android.com/identity/sign-in/restore-credentials)). **Auto Backup** restores "whenever
the app is installed... or by running adb install", but says: "To back up user credentials and authentication tokens...
use Block Store APIs" ([Android, Auto Backup](https://developer.android.com/identity/data/autobackup)). All three need a
Google account with backup on and a screen lock, which budget Indian phones often lack. Play Integrity's `deviceRecall`
(beta) recalls "per-device data even after your app is reinstalled or the device is reset", for abuse flags, within
10,000 requests a day ([Play Integrity](https://developer.android.com/google/play/integrity/overview)). Apple's
equivalents were not confirmed (not verified); iPhone is not in this release.

### Generated names collide at a few thousand users unless uniqueness lives on the id

Production generators use adjective-noun-number templates with a profanity blocklist and a database check
([unique-username-generator](https://classic.yarnpkg.com/en/package/unique-username-generator)). With a 0 to 9999
suffix, noun-only names reach a **50% duplicate chance at about 3,700 users** and adjective-noun-number at about 35,000
([simple_username_generator](https://pub.dev/documentation/simple_username_generator/latest/)); random picks "collide
quickly" unless the word list is designed for it ([nullprogram, 2021-09-14](https://nullprogram.com/blog/2021/09/14)).
So keep uniqueness on the opaque id, let the display name repeat, and let the person re-roll a few times rather than
type, which avoids a profanity filter on user input and impersonation (own inference). Reddit and Tenor make the handle
permanent; Discord lets display names change any time ([Discord](https://discord.com/blog/usernames)). How Reddit builds
its names, and any Indian-language-safe word list, were not found.

### Abuse control is graduated trust, not identity

Guidance converges on friction at sign-up, low privileges for new accounts, monitoring afterwards, and hash matching
against removed content. Reddit's Contributor Quality Score ranks accounts on past actions, "network and location
signals" and account security, and its Reputation filter holds posts from "unestablished accounts" ([Reddit Help,
CQS](https://support.reddithelp.com/hc/en-us/articles/19023371170196-What-is-the-Contributor-Quality-Score); [Reputation
filter](https://support.reddithelp.com/hc/en-us/articles/27441485903124-Reputation-filter); snippets, not verified).
Discord's server levels gate on a verified email, then 5 minutes of account age, then 10 minutes of membership, then a
verified phone ([Discord Help](https://support.discord.com/hc/en-us/articles/216679607)); the only concrete numbers
found, and for chat. GOV.UK's guidance of 2021-06-29 asks platforms with anonymous accounts for sign-up verification,
age assurance, telling suspended users why and for how long, and easy reporting
([GOV.UK](https://www.gov.uk/guidance/anonymous-or-multiple-account-creation-improve-the-safety-of-your-online-platform)).
Stripe holds sign-ups when a device or IP "has already produced several sign-ups in a 24-hour window"
([Stripe](https://stripe.com/resources/more/how-to-detect-fake-users-and-multiaccount-sign-up-abuse)). Ofcom groups
pHash, wHash and Meta's PDQ as the way to compare uploads "against a database of hashes of known offending content"
([Ofcom](https://www.ofcom.org.uk/__data/assets/pdf_file/0036/247977/Perceptual-hashing-technology.pdf)); the best
published false-positive rate is **3 in 100 million**, and small adversarial edits evade them ([arXiv
2208.11147](https://arxiv.org/pdf/2208.11147)). Nobody publishes a report-count threshold. Shadow-banning an anonymous
user is weak because a new account takes seconds; device recall and hash matching survive that (own inference).

### Indian law: Rule 3 applies at any size, and February 2026 shortened every clock

An app that hosts uploads is an intermediary and owes the Rule 3 due diligence of the IT Rules 2021 whatever its size:
published terms and privacy policy, a grievance officer who acknowledges within 24 hours, takedown on court or
government order, preservation of removed content for 180 days, retention of registration information "one hundred and
eighty days after any cancellation or withdrawal of his registration", and information to authorised agencies "not later
than seventy two hours" ([Legal500,
2022-05-09](https://www.legal500.com/intelligence/india/media-telecoms-it-entertainment/compliances-by-an-intermediary-under-information-technology-intermediary-guidelines-and-digital-media-ethics-code-rules-2021);
[SCC Online,
2021-07-12](https://www.scconline.com/blog/post/2021/07/12/information-technology-intermediary-guidelines-and-digital-media-ethics-code-rules-2021-3/)).
Rule 4 (chief compliance officer, first-originator tracing, voluntary verification) applies only above **50 lakh
registered Indian users** ([PRS
India](https://prsindia.org/billtrack/the-information-technology-intermediary-guidelines-and-digital-media-ethics-code-rules-2021)).
The amendment notified on 2026-02-10 as G.S.R. 120(E), in force 2026-02-20, cut the order-based takedown from 36 hours
to **3 hours**, grievance disposal from 15 days to **7 days** and the intimate-imagery clock from 24 hours to **2
hours**, moved the user notice to "at least once every three months", and added labelling and provenance duties for
synthetically generated information ([MediaNama,
2026-02](https://www.medianama.com/2026/02/223-meity-amendments-it-rules-synthetic-media-deepfakes/);
[LiveLaw](https://www.livelaw.in/top-stories/centre-notifies-it-rules-amendment-to-regulate-ai-generated-and-synthetic-content-522623));
Legal500's figures differ and the gazette was not read ([Legal500,
2026](https://www.legal500.com/intelligence/india/media-telecoms-it-entertainment/2026-it-rules-amendments-ai-content-labelling-and-intermediary-obligations);
not verified). CERT-In's directions of 2022-04-28 make every intermediary "enable logs of all their ICT systems and
maintain them securely for a rolling period of 180 days within the Indian jurisdiction" and report incidents within 6
hours ([PIB, 2022-04-28](https://pib.gov.in/PressReleasePage.aspx?PRID=1820904)).

### DPDP: an anonymous account is still personal data, and the children's duties bite from May 2027

The DPDP Act 2023 covers "any data about an individual who is identifiable by or in relation to such data", and
commentators read device ids and IP addresses into that ([dpdpa.com,
s.2](https://dpdpa.com/dpdpa2023/chapter-1/section2.html);
[Chambers](https://chambers.com/articles/s-r-data-defining-the-scope-of-personal-data-in-digital-india)); an app-issued
id with upload records and logs is therefore a Data Principal record with notice, security, breach, erasure and
grievance duties attached. A child is anyone under 18; s.9 demands "verifiable consent of the parent" and bans "tracking
or behavioural monitoring of children or targeted advertising directed at children", with **₹200 crore** noted against
each ([dpdpa.com, s.9](https://dpdpa.com/dpdpa2023/chapter-2/section9.html)). The Rules were notified on 13 or 14
November 2025 (sources differ, not verified); Rules 1, 2 and 17 to 21 apply now, Rule 4 at twelve months, and Rules 3, 5
to 16, 22 and 23 at eighteen months, which timelines put at **13 May 2027** ([dpdpa.com, Rule
1](https://www.dpdpa.com/dpdparules/rule1.html); [dcomply](https://dpdpa.dcomply.in/rules/)). From then: a
plain-language notice (Rule 3), security with logging (Rule 6), breach notice to each person and a 72-hour report to the
Board (Rule 7), retention of "personal data, traffic data and logs" for at least one year after erasure (Rule 8(3)), a
published contact (Rule 9), grievance answers within at most 90 days (Rule 14), and parental consent through identity
details the app holds, details the parent gives, or a DigiLocker-style token (Rule 10) ([Rule
7](https://www.dpdpa.com/dpdparules/rule7.html); [Rule 8](https://www.dpdpa.com/dpdparules/rule8.html); [Rule
10](https://www.dpdpa.com/dpdparules/rule10.html); [SCC Online,
2025-12-26](https://www.scconline.com/blog/post/2025/12/26/digital-personal-data-protection-rules-2025-key-highlights/)).
A self-ticked "I am 18" box is not parental consent once the app knows it has a child
([GovernanceDocs](https://governancedocs.com/verifiable-parental-consent/)). The Act does not say how a general-audience
app must learn that a user is a child; it makes the app liable if it processes a child's data without consent.

### Both stores already demand terms, report, block and in-app deletion

Google Play's UGC policy requires terms that "define objectionable content and behaviors" accepted before upload, "an
in-app system for reporting and blocking objectionable UGC and users", ongoing moderation, a content rating that
describes the UGC, and, for incidental sexual content, hiding behind "at least two user actions" and "a neutral age
screen" ([Google Play UGC policy](https://support.google.com/googleplay/android-developer/answer/9876937)). An app that
creates accounts must offer in-app deletion plus a web link, and may keep data "for legitimate reasons such as security,
fraud prevention, or regulatory compliance" only if it says so ([Google Play, account
deletion](https://support.google.com/googleplay/android-developer/answer/13327111)). The Child Safety Standards policy
covers Social and Dating apps and, from 2026-08-26, anonymous and random chat apps; a sticker app under Communication or
Entertainment is outside it unless it adds profiles and following ([Google Play, Child Safety
Standards](https://support.google.com/googleplay/android-developer/answer/14747720)). Apple's 1.2 asks for filtering, "A
mechanism to report offensive content", "The ability to block abusive users" and published contact information; 1.2.1(a)
wants "an age restriction mechanism based on verified or declared age"; 5.1.1(v) wants in-app deletion; and 4.8 drops
the Sign in with Apple duty when an app "exclusively uses your company's own account setup and sign-in systems" ([App
Store Review Guidelines](https://developer.apple.com/app-store/review/guidelines/)). An anonymous-only system needs no
third-party login; blocking an uploader is the one store requirement the current report flow lacks.

## 4. Gaps

Where the notes are silent or unverified: Reddit's generated-name format (its page returned 403); Sticker.ly's sign-in
providers and whether an upload needs one (the phone pull of TODO point 17 can answer it); Apple persistence across
reinstall; whether Supabase counts anonymous users as MAU, how it rotates refresh tokens (which decides whether a
backed-up token stays valid), and how long it keeps its own logs on the free plan, which matters because CERT-In's duty
falls on the intermediary, not its vendor. The gazette texts of the IT Rules and the DPDP Rules were not read:
sub-clause numbering comes from commentary, Legal500 and MediaNama disagree on some February 2026 figures, the DPDP
Rules' G.S.R. number and date differ between sources, nobody has ruled whether a device id or IP alone is personal data,
no source confirms that hashed identifiers satisfy the registration-data rule, and whether the Rule 3(3) synthetic-media
duties bind every intermediary offering generation tools or only the significant ones is read differently by the two
outlets. No platform publishes a report-count threshold.

Where the repository is short: no user table, upload path, block-user function, web deletion form or named grievance
officer, and the takedown email is empty. The public copy, the draft listing and the Data safety answer all say "no
account". User uploads would skip the `policy.py` safety screen unless routed through the worker like collected images.
Nothing stores a hashed sign-up IP or device signal, so today's 180-day registration record would be an id and a
timestamp only.

## 5. Resolution path (easiest first)

**What "no one is traceable" can mean.** The app can promise that it never asks for, stores or shows a name, email,
phone number or contact list; an uploader is an opaque id and a generated name; nobody browsing Discover, and no admin
screen, can get from a sticker to a person. It cannot promise "we keep nothing". Under the IT Rules it must keep what it
collected at registration for 180 days after the account is deleted and answer a lawful request within 72 hours; under
CERT-In's directions it must keep system logs for a rolling 180 days; from 13 May 2027, under DPDP Rule 8(3), it must
keep personal data, traffic data and logs for a year after erasure. What it keeps can be small and hashed: the id, the
generated name, creation and upload times, and a salted hash of the sign-up IP and a device signal, so "was this the
same device as account X?" can be answered without the database being a directory of people; no Indian source confirms
that hashed values satisfy the registration-data rule (design judgement, not verified). The privacy notice must say
exactly this, because DPDP Rule 3 and Google's deletion policy both require retention to be disclosed. Tracing to a real
person is a Rule 4 duty above 50 lakh users and does not apply.

**Step 1, the account (about a day; free plan).** Switch on anonymous sign-ins with Turnstile in front. The phone calls
`signInAnonymously()` the first time the person taps Upload, never at install, so browsing stays account-free and MAU
grows only with uploaders. Add a `profiles` table keyed to `auth.users.id` with an immutable generated `handle` (unique;
for deep links and moderation) and a changeable `display_name` (not unique; from a curated adjective-noun list with a
profanity blocklist; re-roll a few times, never type). Row-level security: a person inserts and updates only their own
profile, `to authenticated` with `check (id = auth.uid())`; everyone reads handle and display name only; uploads carry
`owner uuid`, insert is `to authenticated with check (owner = auth.uid())`, the owner may delete their own rows,
everyone reads only `status = 'published'` as the discover views do, and admin policies stay on `is_admin()`. Do not
copy Supabase's "permanent users only" restrictive policy: here `is_anonymous = true` is the normal state, so no upload
policy may test the claim; keep it for a later "verified uploader" tier. The 30-day cleanup of idle anonymous users must
skip anyone with a profile or an upload. Every upload runs through the same `policy.py` hard rules as a collected image
before it is published: the never-publish list applies as to the worker's output, an upload showing a child is never
18+, and 18+ uploads go only to the gated lane.

**Step 2, the words and the store duties (about a day of writing).** A terms screen before the first upload that defines
objectionable content. In-app account deletion that removes the profile and unpublishes the uploads at once and keeps
the retained record for the legal period, with that said in the notice. A web deletion form that takes the handle plus a
deletion code shown in the app (design judgement: an id-only account needs some proof of ownership). Block-a-user in the
app. A grievance officer's name and contact published in the app and on the site, with the 24-hour acknowledgement and
7-day disposal in the terms. New wording for the privacy page, terms, listing and Data safety answers. None of this
costs money.

**Step 3, abuse controls (one to two days).** Per-account upload limits in a `security definer` RPC that counts uploads
in the last hour and day, like the flood guard in `report_content`. New-account quarantine: the first N uploads of a
profile younger than X days go to `held` and appear nowhere until an admin publishes them, like Tenor's hold; after
that, uploads publish straight away and the existing three-reporter hide takes over. Hash matching: sha256 and pHash of
every upload are checked against `takedowns` before anything is stored, which the takedown rule already demands; PDQ
later if memes recompress past pHash. Play Integrity standard requests on upload, within the free 10,000 a day, and
`deviceRecall` set when an account is banned so a reinstall does not clear the slate (beta; check availability first).
The per-IP sign-up limit stays at Supabase's 30 an hour. A suspended uploader is told why and for how long. No guide
gives thresholds, so N, X and the limits become `settings` knobs like `auto_hide_reports`.

**Step 4, surviving a reinstall (one to two days, Android only).** Keep the account secret in Block Store with
`setShouldBackupToCloud(true)` only when `isEndToEndEncryptionAvailable()` is true, and a non-secret "an account exists"
marker in Auto Backup so the app can say "your account could not be restored" instead of silently making a new one.
Store either the Supabase refresh token (one refresh chain; it goes stale if Supabase rotates it, not verified) or an
app-owned random secret that an Edge Function exchanges for a session (more robust; own inference). Both fail with no
Google account, no screen lock or backup off, so offer an optional recovery code at creation: a one-time phrase the
person screenshots; typing it on a fresh install restores the account. No vendor documents that pattern; it is design
judgement. Passkeys are closed to anonymous users and have no Kotlin SDK, so they are out. iPhone is unknown and not in
this release.

**Step 5, the optional email upgrade (half a day).** "Add an email to recover your account" in settings: `updateUser({
email })`, verify by link or code, `refreshSession()` so `is_anonymous` flips, and the documented merge recipe if the
email already belongs to another account. Supabase's built-in email sends 2 messages an hour on every plan, so a custom
SMTP sender comes first. The email is the one piece of personal data the app would then hold, and the first crack in "no
one is traceable"; whether to offer it is the owner's call.

**Step 6, record keeping (paper, ongoing).** Write down what the registration record holds (id, handle, created_at,
hashed IP, hashed device signal) and that it is kept 180 days after deletion; which logs count as CERT-In's "ICT system
logs" and where they live for 180 days (if Supabase's free-plan retention is shorter, ship logs to a free sink); and,
from 13 May 2027, one year of personal data, traffic data and logs after erasure, a breach plan with the 72-hour report,
a published grievance period of at most 90 days, and the contact in-app. Supabase Pro would change only log retention
and leaked-password protection; it is paid and an owner decision, not an assumption here.

### Minors: the options, with costs, not a decision

| Option | What it is | Cost |
|---|---|---|
| A. Self-declared adult gate | Before the first upload, "I am 18 or over", like the 18+ lane today; under-18s keep browsing and get no account | Cheapest; both stores accept declared age (Apple 1.2.1(a)); commentary says a tick-box is not parental consent, so the s.9 exposure returns the day the app learns a user is a child |
| B. Neutral age screen | Google's term: a birth-date or age question that does not hint at the right answer, before account creation; under-18s get no account | Still cheap; the collected age is itself personal data and tells the app who is a child; a retry after a wrong answer must be blocked |
| C. Parental consent route (from 13 May 2027) | Rule 10: a parent who is a registered adult user, or a DigiLocker-style token, consents for the child | Real engineering and a verified-identity flow for the parent, which contradicts "no one is traceable" for that parent; the app then knowingly holds children's data under the ₹200 crore schedule |
| D. No tracking of anyone | No behavioural profiling or ad targeting for any account; the daily-rotating use hash stays the only telemetry | Removes the s.9(3) exposure without knowing ages; limits point 18(b) (Wrapped, matches, suggestions) to on-device computation or explicit opt-in |

The 18+ lane stays age-gated, blurred and off by default under every option, and an upload that shows a child is never
18+ whatever the uploader declares. Options A and D are the floor; B or C is the owner's call, and C is not possible
before the Rules start.

### Two findings that belong in other pages

**February 2026 IT Rules amendment.** `docs/CONTENT_POLICY.md` carries the 3-hour and 2-hour clocks and the AI-generated
label. It does not carry the 7-day grievance disposal, the user notice every three months, a named grievance officer, or
the Rule 3(3) duties on anyone offering tools that create synthetically generated information: prevent unlawful output,
"prominently label the content in a manner that is easily noticeable", add provenance metadata where feasible, never let
labels be removed. Whether that rule binds every such intermediary or only the significant ones is unresolved. Belongs
in CONTENT_POLICY and STATUS ([MediaNama,
2026-02](https://www.medianama.com/2026/02/223-meity-amendments-it-rules-synthetic-media-deepfakes/); [SpicyIP,
2026-02](https://spicyip.com/2026/02/regulating-artificially-generated-media-unpacking-the-amendments-to-the-it-rules.html)).

**DPDP timeline.** The Act was gazetted on 2023-08-11 ([FPF,
2023-08-15](https://fpf.org/blog/the-digital-personal-data-protection-act-of-india-explained/)); the Rules were notified
on 13 or 14 November 2025; consent managers (Rule 4) start in November 2026; the duties that touch this app (notice,
security, breach, retention, children, rights, contact) start on 13 May 2027 ([dpdpa.com, Rule
1](https://www.dpdpa.com/dpdparules/rule1.html); [dcomply](https://dpdpa.dcomply.in/rules/)). Both stores already
require most of the same mechanics, and the IT Rules' 180-day retention applies now. Belongs in STATUS and
`docs/PLAY_STORE_LAUNCH.md`.

## 6. Open questions for the owner

1. Minors: options A and D as the floor, and then B (neutral age screen), C (parental consent from May 2027), or
   neither?
2. Is the display name shown next to a sticker in Discover, or only "community", with the name kept for moderation?
3. Is the optional email upgrade (step 5) allowed at all, given it makes the people who opt in traceable to an email?
4. Quarantine knobs: how many first uploads are held, and for how many days is an account "new"?
5. Who is the grievance officer? The IT Rules want a named person with published contact details; the takedown email is
   still empty.
6. The recovery code: offer it, knowing people will screenshot it into their gallery, or rely on Block Store alone?
7. Play Integrity and `deviceRecall`: attest every upload (10,000 a day free; recall is beta), or stay with hashes and
   rate limits only?
8. Supabase Pro: wanted for log retention, leaked-password protection or MAU headroom? It is paid and needs the owner's
   approval.
9. The name word list: English only, or Hinglish words too, and who curates it for words that are slurs in Indian
   languages?
