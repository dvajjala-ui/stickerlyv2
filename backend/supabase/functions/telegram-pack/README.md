# `telegram-pack` Edge Function

Paste a Telegram sticker pack link in the app and the pack comes into the person's own library (it is never
published). Telegram gives sticker files to bots only, so this function asks for them with the owner's bot. The bot's
token stays here: it is in no answer and no log line.

## Switch it on (owner, about 5 minutes)

Until this is done the app says "Telegram import isn't switched on yet."

1. **Make the bot.** In Telegram open **@BotFather** (blue tick), send `/newbot`, then type any name
   (for example `StickerDock`) and a username that ends in `bot` (for example `stickerdock_import_bot`).
   BotFather answers with a token like `1234567890:AA…`. Treat it like a password: don't put it in chat, Git or the app.
   The bot needs no other setting and nobody has to talk to it.
2. **Apply the migration** `backend/supabase/migrations/20261225000001_telegram_requests.sql` the way the other
   migrations are applied. It adds the hourly limit. Without it every request is refused.
3. **Store the token.** Supabase Dashboard → Edge Functions → Secrets → add key `TELEGRAM_BOT_TOKEN`, paste the token,
   Save.
4. **Deploy.** From the `backend` folder:
   ```bash
   supabase functions deploy telegram-pack --no-verify-jwt --project-ref <project-ref>
   ```
5. **Try it.** Use the project's publishable key (the one in the app, not the secret one):
   ```bash
   curl -H "apikey: <publishable key>" "https://<project-ref>.supabase.co/functions/v1/telegram-pack?set=<pack name>"
   ```
   The pack name is the last part of a link: `https://t.me/addstickers/<pack name>`. You should see its title and list.

If the token ever leaks, send `/revoke` to @BotFather and store the new one (step 3). No new deploy is needed.

## Requests

`GET`, with the project's publishable (or older anon) key in `apikey`. The key is no JWT, so `verify_jwt` is off in
`config.toml` and the function compares the key itself.

| request | answer |
| --- | --- |
| `?set=NAME` | `{"name", "title", "stickers": [{"id", "kind": "still" \| "video" \| "tgs", "emoji", "size"}]}` |
| `?set=NAME&file=ID` | the bytes of that sticker: WebP, WebM or gzipped Lottie (`.tgs`), at most 1 MB |

`ID` is Telegram's `file_unique_id`, which cannot be used to download anything from Telegram. It is looked up in the
named pack each time, so the function is no way to reach other Telegram files.

| status | `error` | meaning |
| --- | --- | --- |
| 400 | `bad_request` | the name or id does not look like one |
| 401 | `unauthorized` | missing or wrong `apikey` |
| 404 | `not_found` | no such pack, or no such sticker in it |
| 405 | `method_not_allowed` | only `GET` |
| 413 | `too_large` | the file is over 1 MB |
| 422 | `not_stickers` | a custom emoji or mask set |
| 429 | `busy` | the hour's requests are used up, or Telegram asked the bot to slow down |
| 502 | `telegram_unavailable` | Telegram did not answer properly within 12 seconds |
| 503 | `not_configured` | no `TELEGRAM_BOT_TOKEN`, or Telegram refuses it |
| 500 | `server_error` | for example the migration is missing; see the function's logs |

**Limits:** 1500 requests an hour from one address and 15000 from everybody (a pack of 120 is 121 requests), counted in
`telegram_requests` with a hash of the address that changes daily. Supabase's free plan counts every request as an
Edge Function call, refused ones too.

**Caching:** a pack's list is kept 5 minutes in the running function; phones may keep a list 5 minutes and a file an hour.

## Tests

`lib.ts` uses no Deno APIs. `backend/supabase/test/telegram-pack.test.mjs` runs it under Node against a stand-in for
Telegram, and the migration on PGlite: `cd backend/supabase/test && npm test`. The answers follow
https://core.telegram.org/bots/api as read on 24 Dec 2026; it has not been tried against Telegram itself.
