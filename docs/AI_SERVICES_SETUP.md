# AI services: what each does here, its key, what it may see, its limits

Where every key is kept: [KEYS.md](KEYS.md). Why these models: [MODELS_AND_SOURCING.md](MODELS_AND_SOURCING.md). What
the providers' own pages say: [research/free-ai-providers.md](research/free-ai-providers.md). GPT works on the server
through the owner's ChatGPT login, without a key: [GPT_EDITOR.md](GPT_EDITOR.md).

## For all of them
- A key is never in Git, a chat or a screenshot. The live factory reads it from a GitHub secret, a run on a PC from
  the project's `.env`.
- Our own checks (child, nudity, real person, slur) always run as well. No service replaces them.
- The 18+ vault never leaves the phone. A picture that a user uploads goes to Groq and, once it is public, to GPT's
  daily review. It never goes to Gemini or Cloudflare.
- No paid plan without the owner's yes.

| Service | Does | State, 25 Dec 2026 | GitHub secret |
| --- | --- | --- | --- |
| Groq | Reads every picture, checks our captions, names packs, writes captions when GPT does not | Live | `GROQ_API_KEYS` |
| Gemini | Search words, film and song, a second look at safety, captions that are almost the same | Live | `GEMINI_API_KEY` |
| Cloudflare | Stands in for Gemini, can draw stickers | Refused us (403) on 23 Dec; drawing is off | `CLOUDFLARE_ACCOUNT_ID`, `CLOUDFLARE_API_TOKEN` |
| Sticker judge | Looks at the finished sticker: send it or not? | Built, no key yet | `JUDGE_API_KEY` |
| NVIDIA | Comparing models by hand | On a PC only | none |

**To add a secret:** open the factory's repository on GitHub ([KEYS.md](KEYS.md) says which), Settings, Secrets and
variables, Actions, New repository secret. Use the name from the table and paste the key. A service without a key is
left out and the rest goes on. Which model a service uses is a repository variable: `.github/workflows/worker.yml`
has the names and what is used without one.

## Groq
- **Key:** https://console.groq.com/keys, Create API Key. Several keys go into the one secret, with commas between.
  The others are a spare for when the first is refused, not more allowance: getting round a limit with more accounts
  is not allowed, and the factory does not do it.
- **Sees:** every picture, uploads too, and our captions. Groq says it keeps no data by default (read 23 Dec 2026,
  https://console.groq.com/docs/your-data).
- **Limits** for reading pictures (read 23 Dec 2026): 10 requests a minute, 100 a day, 8,000 tokens a minute, 200,000
  tokens a day. The last one decides: about 46 pictures a day. The rest waits for the next run.

## Gemini
- **Fills in** search words in Hinglish and English, mood, occasion, printed words, film, famous line and song. The
  search words become tags, so that the app finds the sticker (`settings.metadata`).
- **Second look at safety** (explicit, child, real person): the stricter answer counts. A public sticker that then
  breaks a safety rule is hidden.
- **Captions** (`settings.embeddings`): a new one that is almost the same as a public one in its category (0.93 or
  more) is refused.
- **Key:** https://aistudio.google.com/apikey, Create API key.
- **Sees:** collected pictures, the owner's own uploads and the words on public stickers. In the free tier Google may
  use them to improve its products, and people may read them. Is that all right for us? Open, the owner decides
  ([MODELS_AND_SOURCING.md](MODELS_AND_SOURCING.md)).
- **Limits:** Google does not publish the free numbers. They count per project, not per key, and start again at
  midnight Pacific time (read 10 Dec 2026). Ours: `per_day` in both settings, live 100 pictures and 200 captions.
- **Model:** `gemini-flash-lite-latest`, a name that follows Google's current one. The fixed name
  `gemini-2.5-flash-lite` gave us an error 404.

## Cloudflare Workers AI
- **Stand-in:** a Llama model reads the picture for search words when Gemini cannot answer.
- **Drawing** (FLUX.2 klein, `settings.art`): an invented character for a topic of the day, or a weak collected picture
  drawn again. Off until the owner has judged samples. This makes 20 and publishes nothing:
  `python -m stickerworker art-samples --count 20 --out <folder>` in `backend/worker`.
  A picture with a real person, a child or somebody's mark is never drawn again. What is drawn carries the AI label
  and keeps the credit of its source.
- **Key:** a free account at https://dash.cloudflare.com/sign-up. The account ID is on the page Workers & Pages. The
  token: https://dash.cloudflare.com/profile/api-tokens, Create Token, template **Workers AI**.
- **Sees:** the same pictures as Gemini; for drawing only collected ones. Cloudflare says that both models keep
  nothing (read 10 and 23 Dec 2026).
- **Limits:** 10,000 free "neurons" a day for the whole account, new at 05:30 Indian time. After that calls fail, and
  there is no bill. A drawing costs about 110. Drawing stops at 5,000, so that half is left for the stand-in.

**When a run says `broken_cloudflare: http_403`,** the token or the account ID is wrong, not our code. Test them in
PowerShell with your own two values:

```powershell
$acc="YOUR_ACCOUNT_ID"; $tok="YOUR_TOKEN"
try { Invoke-RestMethod -Method Post -Uri "https://api.cloudflare.com/client/v4/accounts/$acc/ai/run/@cf/meta/llama-3.2-11b-vision-instruct" -Headers @{Authorization="Bearer $tok"} -ContentType "application/json" -Body '{"messages":[{"role":"user","content":"say hi"}]}' } catch { "ERR: "+$_.Exception.Message; $_.ErrorDetails.Message }
```

- It answers: both work. Put them into the GitHub secrets again, one may have a typing mistake.
- 403: the token has no permission for Workers AI, or the account ID is wrong. Make the token again from the template.
- It asks for Meta's licence: send the same call once with the body `{"prompt":"agree"}`.

## Sticker judge
Looks at the finished sticker as small as a chat shows it. It works with any picture model that takes OpenAI's kind of
request. `gemini-flash-lite-latest` is set, so its key is made like Gemini's. Before that key goes in:
1. Set `sticker_judge` to `record` in the `quality_gate` row of the `settings` table (the admin has no switch for it).
   Without that it holds stickers back from the first run (`enforce`).
2. It would see every new sticker, users' uploads too. Those may not go to a free Gemini key, so they have to be left
   out of it first (not built).

## NVIDIA, on a PC only
Its free models are for trying things out, not for a running service (read 10 Dec 2026), so this key never goes to
GitHub. Key: https://build.nvidia.com, a model's page, Get API Key. To see what one of its models says about a
picture, in `backend/worker` with the factory's Python active (`--model nvidia/...` takes another model):

```powershell
$env:NVIDIA_API_KEY="your-nvidia-key"; python -m tools.nvidia_bench C:\path\to\picture.jpg
```
