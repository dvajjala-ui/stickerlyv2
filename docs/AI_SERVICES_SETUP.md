# Free AI services — what the owner has to set up

Owner, 10 Dec 2026: use three free services next to the paid Codex (ChatGPT) plan.
Research and limits: [research/free-ai-providers.md](research/free-ai-providers.md). Plan: TODO point 24.

The order below is the order we build in. **Only step 1 (Gemini) is built so far** — the code is in and tested, it
just needs the key and the switch. Steps 2–4 are not built yet; their setup is here so the keys can be made now.

Golden rules (true for every service here):
- A key is **never** committed to Git. It goes in a GitHub Actions **secret** (for the worker) or the local `.env`.
- Our own safety checks (child, nudity, real person, slur) always run after the service. No free filter replaces them.
- We send **collected public pictures only** — never a user's own upload or the 18+ vault — to a free tier that may
  train on the data.

---

## Step 1 — Gemini (picture metadata) — BUILT, needs your key

What it does: a second vision model looks at each collected picture and fills search words (Hinglish + English),
mood, the occasion, the words written on the picture, a description, emoji, the meme-template name, and a **second
opinion** on the three safety flags. The worker keeps the stricter of the two safety opinions, so this can only
tighten safety, never loosen it. Better search words mean the app finds the sticker.

### What you do (about 3 minutes)
1. Go to **https://aistudio.google.com/apikey** (sign in with your Google account).
2. Click **Create API key** → copy it (starts with `AIza…`).
3. Put it in GitHub so the worker can use it (the worker runs in GitHub Actions):
   - Open **https://github.com/dvajjala-ui/stickerlyv2/settings/secrets/actions**
   - **New repository secret** → Name: `GEMINI_API_KEY` → Secret: paste the key → **Add secret**.
4. Tell me "the Gemini key is in", and I will:
   - turn the stage on (`settings.metadata.enabled = true`, start small at ~30 pictures a day);
   - run it once on a handful and show you the search words in the admin;
   - watch the first day's free-tier usage before opening it up.

Nothing happens until both the key is set **and** I turn the switch on, so adding the key is safe.

### Where it shows up
- The picture's search words land in the sticker's **tags**, so app search finds it (for example typing "gussa"
  or "monday").
- You will not see a new kind of sticker — this makes the ones we already publish **findable**, and gives a second
  safety opinion on every picture.

### Optional env (only if you want to change the model)
`GEMINI_MODEL` (default `gemini-flash-lite-latest`, the rolling alias for the current stable Gemini Flash-Lite — a pinned `gemini-2.5-flash-lite` 404s in this timeline), `GEMINI_BASE_URL` (default Google's OpenAI-compatible endpoint).

---

## Step 2 — Cloudflare Workers AI (metadata fallback + search) — NOT BUILT YET

What it will do: the metadata fallback for the days Gemini's free limit runs out (Llama 3.2 vision, ~500 pictures a
day, and it does **not** train on our data), plus text embeddings for near-duplicate captions and "more like this".

### What you do (when we get to it)
1. Make a free account at **https://dash.cloudflare.com/sign-up**.
2. Find your **Account ID**: Cloudflare dashboard → right sidebar on any domain/Workers page, or
   **https://dash.cloudflare.com/** → Workers & Pages (the ID is in the URL and the sidebar).
3. Make an API token: **https://dash.cloudflare.com/profile/api-tokens** → **Create Token** → use the
   **Workers AI** template (read is enough for us) → copy the token.
4. Add two GitHub secrets (same place as above): `CLOUDFLARE_ACCOUNT_ID` and `CLOUDFLARE_API_TOKEN`.

The 10,000 free "neurons" a day are shared across every Cloudflare job; past the limit calls just fail (no bill).

---

## Step 3 — Cloudflare FLUX.2 klein (new sticker pictures) — NOT BUILT YET

What it will do: restyle a good-moment-but-poor-quality photo into clean sticker art, and redraw a blurry meme
template. Same Cloudflare key as step 2 — no extra setup. Hard limit: never restyle a real person into anything
sexual, never remove a watermark or credit; restyled stickers keep the AI-generated label and the source credit.
I'll build it behind its own switch and we start at ~10 a day for you to judge in the admin.

---

## Step 4 — NVIDIA (tests only, your PC) — NOT BUILT, and never in the pipeline

What it is for: comparing image editors (Qwen-Image-Edit, FLUX Kontext), OCR and a content-safety model on the same
pictures before we choose. NVIDIA's free endpoints are **licensed for prototyping only**, so this key stays on your
PC and never goes into a GitHub secret or the live worker.

### What you do (only when we run a comparison)
1. Make a free account at **https://build.nvidia.com/** → **Get API Key** on any model page.
2. Keep the key in a local note or `.env` on your PC. Do **not** add it to GitHub.

---

## Summary — what to make now

| Service | Make a key at | Where it goes | Needed for |
| --- | --- | --- | --- |
| **Gemini** | aistudio.google.com/apikey | GitHub secret `GEMINI_API_KEY` | Step 1 (ready now) |
| Cloudflare | dash.cloudflare.com | GitHub secrets `CLOUDFLARE_ACCOUNT_ID`, `CLOUDFLARE_API_TOKEN` | Steps 2–3 (later) |
| NVIDIA | build.nvidia.com | a local note on your PC only | Step 4 (tests only) |

Do **Gemini** first — that is the only one wired up. The other two can wait until I build their steps; make their
keys whenever you like.

---

## Troubleshooting: Cloudflare returns 403

If the metadata fallback (or FLUX later) logs `broken_cloudflare: http_403`, the token or account id is the problem,
not our code. Test the token yourself (PowerShell; paste the output back, it has no token in it):

```powershell
$acc="9ead015f59cf17f4d87729203e6d5138"; $tok="PASTE_CLOUDFLARE_API_TOKEN"
try { Invoke-RestMethod -Method Post -Uri "https://api.cloudflare.com/client/v4/accounts/$acc/ai/run/@cf/meta/llama-3.2-11b-vision-instruct" -Headers @{Authorization="Bearer $tok"} -ContentType "application/json" -Body '{"messages":[{"role":"user","content":"say hi"}]}' } catch { "ERR: "+$_.Exception.Message; $_.ErrorDetails.Message }
```

- If it prints a reply → the token works; the secret in GitHub may have a typo — re-paste `CLOUDFLARE_API_TOKEN`.
- If it errors 403/authentication → the token is missing **Workers AI** permission, or the **Account ID** is wrong.
  Re-make the token with the *Workers AI* template (Read is enough) and check the account id matches your dashboard.
- Cloudflare powers both the metadata fallback and FLUX sticker art, so this is worth fixing before step 3.

## NVIDIA (tests only, your PC)

Added key `NVIDIABUILD_AUTOGEN_27` as a GitHub secret — note nothing in the worker reads it, by design (NVIDIA's free
tier is licensed for prototyping only, so it never runs in the live pipeline). To compare an NVIDIA vision model with
our Gemini metadata on one picture, on your PC:

```powershell
$env:NVIDIA_API_KEY="your-nvidia-key"; python -m tools.nvidia_bench path	o\picture.jpg
```

(run from `backend/worker` with the worker venv active; `--model nvidia/...` to try a different model).

## Caption embeddings (near-duplicate captions) — Gemini, no Cloudflare

Built on the Gemini key (same as metadata). The `embed` stage gives every published caption a vector; create can
refuse a new caption almost identical to one already published. Both off until you turn them on.

1. Apply the migration once (adds the `sticker_embeddings` table): on the VPS, `python backend/supabase/migrate.py`.
2. Turn the backfill on in settings: `embeddings.enabled = true` (it then embeds ~200 captions a run, capped by
   `embeddings.per_day`). Watch a run, then if you want the duplicate guard, set `embeddings.dedupe = true`
   (threshold 0.93 by default — higher is stricter). Leave `dedupe` off until you have seen the vectors look right.
