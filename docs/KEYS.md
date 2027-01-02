# Keys: what exists, where each is kept, what has to move

Names only. **Never write a value here, in Git, in a chat or in a screenshot.** Checked on 25 Dec 2026 on this PC and in the GitHub settings
(names, never values). The server could not be checked: its SSH key is not on this PC.

## The keys, from most to least powerful
| Key | What it opens | Used by | Kept now |
|---|---|---|---|
| Server SSH key, file `handnavigate_oracle_20261105` | The whole server, and so the two database keys and the ChatGPT login on it | Owner | **Missing on this PC.** Belongs in `C:\Users\<name>\.ssh` |
| `SUPABASE_DB_PASSWORD` (with `_HOST`, `_PORT`, `_USER`, `_NAME`) | Every table, and changing their shape | Database changes from this PC; collector | `.env` of `stickerlyv2` and `stickerdock-database`; the server |
| `SUPABASE_SECRET_KEY` (server key; old name `SUPABASE_SERVICE_ROLE_KEY`) | Read, change and delete everything, past every access rule | Factory, GPT editor, collector | GitHub `stickerlyv2`; `.env` of `stickerlyv2` and `stickerdock-factory`; the server |
| `SUPABASE_ACCESS_TOKEN` | Change the Supabase project itself | Putting the backend live | Nowhere yet. Make one when needed, delete it afterwards |
| Android signing key: `release.jks` and `release.properties`, four `ANDROID_...` secrets | An app update that phones accept as ours | App releases | **Not found:** not on this PC, not in `stickerlyv2`'s GitHub secrets. See below |
| ChatGPT login, `~/.codex/auth.json` on the server | The owner's ChatGPT plan | GPT editor | The server only. It never leaves it |
| Gmail script key | Sending sign-in codes from the owner's Gmail | Database | Supabase Vault; the script's own settings; `stickerlyv2/tools/gmail-sender/ready/` on this PC |
| `GROQ_API_KEYS`, `GEMINI_API_KEY`, `CLOUDFLARE_ACCOUNT_ID` + `CLOUDFLARE_API_TOKEN` | Our AI allowance | Factory | GitHub `stickerlyv2`; Groq's also in `.env` of `stickerlyv2` and `stickerdock-factory` |
| `JUDGE_API_KEY` | The sticker judge's AI | Factory | Does not exist yet (owner) |
| `INTAKE_TOKEN` | Adding pictures to the queue, nothing else | Collector to backend | Does not exist yet. Needed when `intake` goes live. At least 16 characters, or `intake` refuses everything |
| `SUPABASE_PUBLISHABLE_KEY` (public key) and `SUPABASE_URL` | What any visitor may do | App, website, admin | Inside the app and the website for everybody to see. **Not a secret** |

Not made yet: an Apple Developer certificate, a Google Play upload key. Pinterest is a signed-in browser on the server, not a key.

## Fix now (owner)
1. **Find the server's SSH key** on the other computer and copy it to this PC and to one safe place. Without it nobody can update the collector or the editor.
2. **Find or make the Android signing key.** If `C:\Users\<name>\.stickerdock\release.jks` exists on the other computer, copy both files here and to a safe
   place. If it never existed, `tools/release.ps1` makes it. Then run `tools/ci-signing.ps1` once. **Phones refuse an update signed with another key,** so a
   lost key means that everybody has to reinstall. Today preview builds use a key that GitHub's build cache drops after 7 days without an app build.
3. **Delete the GitHub secret `NVIDIABUILD_AUTOGEN_27`** in `stickerlyv2`. NVIDIA's free models are for tests on a PC, and no workflow uses it.
4. **Close GitHub's one key alert** as "used in tests". It is an invented Telegram token from a test that is gone.
5. **The old app's repository `stickerdock`** still holds ten secrets, among them a server key, a database password and a signing key. When the old app is
   switched off, delete them and make the old keys invalid.

## What each repository needs when it takes over
The main repository holds no key. A repository publishes through GitHub once `LIVE` is `on`, and the factory runs by itself once `WORKER_SCHEDULE` is `on`.
"PC" is the repository's own `.env`, which Git ignores.

On 26 Dec the split app and admin got the production Supabase public build variables. The split factory uses the production project URL, Groq and Gemini secrets, and its own named Supabase key in GitHub Actions. Gemini metadata and embeddings passed checks from the split repo before it took over the schedule. Cloudflare's optional fallback credentials remain in the old repo. The named Supabase key can be revoked on its own and has the server role's existing database access.

| Repository | GitHub secrets | GitHub variables | PC | Elsewhere |
|---|---|---|---|---|
| `stickerdock-app` | `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` | `LIVE` | there: address, public key | Its own `tools/ci-signing.ps1` sets the four secrets |
| `stickerdock-site` | none | `LIVE` | none | |
| `stickerdock-admin` | none | `LIVE` (address and public key are built in) | none | Its new address goes into Supabase, Authentication, URL settings |
| `stickerdock-database` | none | none | there: address, public key, database password | Copy `tools/gmail-sender/ready/` from `stickerlyv2` |
| `stickerdock-backend` | none | none | empty: `INTAKE_TOKEN`, `SUPABASE_ACCESS_TOKEN` | `INTAKE_TOKEN` as a Supabase function secret |
| `stickerdock-factory` | `SUPABASE_URL`, `SUPABASE_SECRET_KEY`, `GROQ_API_KEYS`, `GEMINI_API_KEY`, `CLOUDFLARE_ACCOUNT_ID`, `CLOUDFLARE_API_TOKEN`; later `JUDGE_API_KEY` | `WORKER_SCHEDULE` | there; Cloudflare's two are empty | |
| `handNavigation` | none | none | none | Its `.env` is on the server |

GitHub never shows a secret again. So the values come from this PC's `.env`, or from a new key made on the provider's page (Gemini, Cloudflare).

## The plan
1. **Now:** the five points above.
2. **With each switch:** fill in that repository's row, switch it on, see one good run, then delete the same secret in `stickerlyv2`. Factory last: switch
   `WORKER_SCHEDULE` off in the old one first.
3. **One key per service.** Prove restricted access with local fixtures first. Today the old factory, editor and collector use the same server key.
   - Collector: `INTAKE_TOKEN` through the backend. It then needs neither the server key nor the database password.
   - GPT editor: its own `~/stickerdock-editor/.env` and its own Linux user, so that it no longer reads the collector's file.
   - Factory: a role that may touch its queue, stickers, packs and settings, but no accounts, likes or backups.
4. **Then replace the server key and the database password,** because copies of them are in several places. Order: make the new one, put it in every place
   of the first table, see one good run of factory, editor and collector, delete the old one.

## Keeping watch
| Look at | How often | A warning sign |
|---|---|---|
| [GitHub key alerts](https://github.com/dvajjala-ui/stickerlyv2/security/secret-scanning) (free for public repositories) | GitHub sends an email | Any alert that is not a test value |
| [Supabase](https://supabase.com/dashboard) logs and usage | Monthly | Access from unknown places, sudden growth |
| Usage pages of Groq, Gemini and Cloudflare | Monthly | More calls than the factory's own ledger (`ai_calls`) shows |
| Who has access to the GitHub account, and its devices | Every three months | A device or app you don't know |

- **If a key leaks:** make it invalid on the provider's page first, then make a new one. Deleting the text from Git is not enough, because copies stay.
- **Public repositories:** their secrets stay hidden, and GitHub does not give them to changes proposed from a stranger's copy. But everybody who may push can
  use them, so only trusted people get that right. No workflow may ever print one.
- A new computer gets only the `.env` files of the services worked on there.
