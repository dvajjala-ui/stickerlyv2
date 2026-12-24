# Architecture

```
 collectors ──► intake (Edge Function) ──► Supabase: source_images ──► worker (GitHub Actions, Python)
 (HandNavigate,                               ▲  private bucket         prescreen → analyze (Groq) → policy
  admin upload)                               │  "sources"              → create (recipes) → compose packs
                                              │                         → trends
 Admin web (React) ── RLS as admin ───────────┤
                                              ▼
                         stickers / packs / pack_items (public bucket "stickers")
                                              │  discover_* views + RPCs (anon, published only)
                                              ▼
 Phone app (Kotlin Multiplatform + Compose) ── local SQLite library ── WhatsApp provider / keyboard / companion
```

## Mobile (`app/`)
In its own file: [app/ARCHITECTURE.md](../app/ARCHITECTURE.md).

## Backend (`backend/`)
- `supabase/migrations` — schema, RLS, views, RPCs (see the SQL header for the data flow).
- `supabase/functions/intake` — collector endpoint (token, magic bytes, dedup, takedown check).
- `supabase/functions/telegram-pack` — reads a Telegram sticker pack with the owner's bot for the app (see below).
- `worker/` — Python pipeline; `LocalStore` + fake AI for offline dry runs; budgets enforced from `settings`.
- Storage budget: Supabase free = 1 GB files / 5 GB egress. Originals are pruned after use; stickers are ~30–80 KB.
  Move public stickers to Cloudflare R2 (free egress) when egress grows.

## Admin (`admin/`)
Static React SPA; Supabase Auth magic link; all writes through RLS (`is_admin()`), takedowns through `take_down()`.
