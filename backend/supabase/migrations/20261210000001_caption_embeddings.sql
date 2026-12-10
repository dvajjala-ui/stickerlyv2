-- Caption embeddings for near-duplicate detection and "more like this" (ai/embeddings.py, worker `embed` stage).
-- One vector per sticker, stored as a JSON array of floats; similarity is computed in Python (the catalogue is small,
-- so no pgvector extension is needed). Additive and worker-only: the service role writes and reads it, RLS is on with
-- no public policy, and a deleted sticker drops its embedding.
create table if not exists public.sticker_embeddings (
  sticker_id uuid primary key references public.stickers(id) on delete cascade,
  model      text        not null,
  dim        int         not null,
  vector     jsonb       not null,
  created_at timestamptz not null default now()
);

alter table public.sticker_embeddings enable row level security;
