# Product flow — StickerDock v2 (end to end)

The full functional flow of the product in one picture: from where images come in, through the
AI sticker factory, to publishing on Discover, and out to every WhatsApp on the phone. Source of
truth for the details is `PRODUCT.md`, `ARCHITECTURE.md` and `CONTENT_POLICY.md`; the worker stage
order is `backend/worker/stickerworker/pipeline/runner.py` (`STAGES`).

> Mermaid renders automatically on GitHub. In other viewers use a Mermaid preview extension.

```mermaid
flowchart TD
  %% ========= 1. COLLECTION / INTAKE =========
  subgraph intake["1 · Collection / intake"]
    HN["HandNavigate collector<br/>owner's phone (Pinterest etc.)"]
    UP["Admin uploads"]
    FS["Free permitted sources<br/>(worker 'harvest' stage)"]
    EF["intake Edge Function<br/>token · magic bytes · dedup · takedown check"]
    HN --> EF
    UP --> EF
    FS --> EF
  end

  EF --> SRC[("Supabase: source_images<br/>private bucket 'sources'")]

  %% ========= 2. AI STICKER FACTORY (worker) =========
  subgraph factory["2 · AI sticker factory — worker (GitHub Actions, Python)"]
    direction TB
    T["trends"] --> PL["plan<br/>owner topics + trends"]
    PL --> HV["harvest<br/>permitted sources"]
    HV --> LB["library"]
    LB --> PS["prescreen<br/>pHash dedup · quality · OCR (free, local)"]
    PS --> AN["analyze<br/>Groq/Gemini vision: meme? text, emotion,<br/>tags EN+Hinglish, safety flags"]
    AN --> GATE{"policy gate<br/>CONTENT_POLICY"}
    GATE -->|blocked| REJ["rejected / not ingested"]
    GATE -->|ok| MD["metadata<br/>Gemini / Cloudflare tags"]
    MD --> CR["create<br/>recipes: direct · caption · cutout ·<br/>motion · GIF/video · remake"]
    CR --> JUDGE{"sticker judge<br/>is it a real sticker?"}
    JUDGE -->|no| REJ
    JUDGE -->|yes| CMP["compose<br/>build & grow packs"]
    CMP --> US["uses"]
    US --> EMB["embed<br/>caption embeddings:<br/>near-dup guard + 'more like this'"]
  end

  SRC --> T

  %% ========= 3. PUBLISH =========
  EMB --> PUB[("Supabase: stickers · packs · pack_items<br/>public bucket 'stickers'")]
  PUB --> DV["discover_* views + RPCs<br/>anon, published only"]

  %% ========= 4. ADMIN =========
  subgraph admin["3 · Admin web (React SPA, RLS is_admin)"]
    REV["Review sources / stickers / packs<br/>show why hidden"]
    TRN["Trends · budgets · policy"]
    TD["Reports → take_down()<br/>blocks re-ingestion"]
  end
  SRC <--> REV
  PUB <--> REV
  TRN --> PL
  TD --> EF

  %% ========= 5. PHONE APP =========
  subgraph app["4 · Phone app (Kotlin Multiplatform + Compose)"]
    direction TB
    DISC["Discover<br/>trending feed · search · likes · follow packs"]
    AGE{"18+ lane<br/>age gate · blurred until opted in"}
    IMP["Import<br/>WA folder · ZIP/.wastickers · backups ·<br/>photos · share-sheet (resumable, dedup)"]
    AT["AutoTag — ML Kit on-device<br/>captions → search words EN+Hinglish"]
    LIBDB[("Local SQLite library<br/>SHA-256 + dHash dedup")]
    VAULT[("Private vault<br/>offline, never synced/shared")]

    DISC --> AGE
    AGE -->|opted in| LIBDB
    IMP --> AT --> LIBDB
    IMP -->|user's own explicit| VAULT
  end
  DV --> DISC

  %% ========= 6. WHATSAPP EVERYWHERE =========
  subgraph wa["5 · WhatsApp everywhere"]
    direction TB
    SHELF["Shelf: packs on_shelf (3–30 live stickers)<br/>provider lists; data_version bump → auto reload"]
    KBD["StickerDock keyboard (IME)<br/>whole library, any account"]
    COMP["Companion in clone profile<br/>cross-user sync provider"]
    W1["WhatsApp"]
    W2["WhatsApp Business"]
    W3["Dual Messenger / clone"]
    W4["In-app 2nd account"]
    SHELF --> W1
    SHELF --> W2
    SHELF --> W4
    COMP --> W3
    KBD --> W1
    KBD --> W2
    KBD --> W3
    KBD --> W4
  end
  LIBDB --> SHELF
  LIBDB --> KBD
  LIBDB --> COMP
```

## How to read it

1. **Collection** — images arrive from the owner's HandNavigate collector, admin uploads, or the
   worker's own permitted `harvest` sources, all through the `intake` Edge Function (token, magic
   bytes, dedup, takedown check) into the private `source_images` bucket.
2. **AI sticker factory** — the worker runs the ordered stages
   `trends → plan → harvest → library → prescreen → analyze → metadata → create → compose → uses → embed`.
   The **policy gate** and **sticker judge** drop anything that breaks content policy or isn't a real
   sticker.
3. **Publish** — surviving stickers and the packs built from them land in the public `stickers`
   bucket and are exposed to anon users through the `discover_*` views and RPCs (published only).
4. **Admin** reviews sources/stickers/packs, manages trends and budgets, and runs reports →
   `take_down()`, which also blocks re-ingestion.
5. **Phone app** shows Discover (feed, search, likes, follow-packs), gates the 18+ lane, imports
   from many sources (auto-tagged on-device), and keeps one local SQLite library (plus the private
   offline vault for users' own explicit imports).
6. **WhatsApp everywhere** — the local library feeds the shelf (provider packs, auto-reload on
   `data_version` bump), the keyboard (any account), and the companion (clone profile), reaching
   every WhatsApp on the phone.
