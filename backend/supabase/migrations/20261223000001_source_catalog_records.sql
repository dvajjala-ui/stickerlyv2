-- Source catalog, part 3 (owner priorities, 20 Dec): exact facet filters, an intake record for every source, and
-- saved virtual collections. Additive only: no column of source_images changes and nothing is published or hidden by
-- this migration. Eligibility still comes only from the safety flags and the worker's policy.

-- ---------------------------------------------------------------- exact facet indexes
-- The admin's Region / Reaction / Subject / Content label filters (admin/src/api/sources.ts) compare
-- analysis.metadata exactly, through PostgREST's analysis->metadata->>x and ->x paths. These index the same
-- expressions so the filters stay fast as the catalog grows.
create index if not exists source_images_meta_region_idx
  on public.source_images ((analysis->'metadata'->>'region'));
create index if not exists source_images_meta_reaction_idx
  on public.source_images ((analysis->'metadata'->>'reaction'));
create index if not exists source_images_meta_subject_idx
  on public.source_images using gin ((analysis->'metadata'->'subject'));
create index if not exists source_images_meta_labels_idx
  on public.source_images using gin ((analysis->'metadata'->'content_labels'));

-- ---------------------------------------------------------------- intake records
-- One row per source as it arrived: who collected it, from where, under which credit and licence, and where the
-- original sits in the private `sources` bucket. It is written by a trigger, so every intake path (HandNavigate, the
-- worker's harvest and folder intake, admin uploads, creator intake) records it without code of its own. The record
-- is never rewritten: a later edit, rejection or takedown of the source row leaves the provenance as it arrived, and
-- a deleted source keeps its record (source_id becomes null) together with its content hash.
create table if not exists public.source_intake_records (
  id uuid primary key default gen_random_uuid(),
  source_id uuid references public.source_images(id) on delete set null,
  sha256 text not null check (sha256 ~ '^[0-9a-f]{64}$'),
  storage_bucket text not null default 'sources',
  storage_path text not null,
  mime text not null,
  bytes int not null,
  site text not null,
  collector text not null,
  source_url text,
  page_url text,
  author text,
  license text,
  topic_hint text,
  collected_at timestamptz not null,
  recorded_at timestamptz not null default now()
);
create index if not exists source_intake_records_source_idx on public.source_intake_records (source_id);
create index if not exists source_intake_records_sha_idx on public.source_intake_records (sha256);
create index if not exists source_intake_records_collected_idx on public.source_intake_records (collected_at desc);

alter table public.source_intake_records enable row level security;
-- Admins read; nobody edits through the API (the trigger runs as the table owner).
create policy "admins read intake records" on public.source_intake_records for select to authenticated
  using (public.is_admin());
revoke insert, update, delete on public.source_intake_records from anon, authenticated;

create or replace function public.record_source_intake() returns trigger
language plpgsql security definer set search_path = public, pg_temp as $$
begin
  insert into public.source_intake_records (source_id, sha256, storage_path, mime, bytes, site, collector,
    source_url, page_url, author, license, topic_hint, collected_at)
  values (new.id, new.sha256, new.storage_path, new.mime, new.bytes, new.site, new.collector,
    new.source_url, new.page_url, new.author, new.license, new.topic_hint, new.collected_at);
  return new;
end $$;
revoke execute on function public.record_source_intake() from public, anon, authenticated;

drop trigger if exists source_images_intake_record on public.source_images;
create trigger source_images_intake_record after insert on public.source_images
  for each row execute function public.record_source_intake();

-- Every source already in the catalog gets its record once, from what its row holds today.
insert into public.source_intake_records (source_id, sha256, storage_path, mime, bytes, site, collector,
  source_url, page_url, author, license, topic_hint, collected_at)
select s.id, s.sha256, s.storage_path, s.mime, s.bytes, s.site, s.collector,
  s.source_url, s.page_url, s.author, s.license, s.topic_hint, s.collected_at
from public.source_images s
where not exists (select 1 from public.source_intake_records r where r.source_id = s.id);

-- ---------------------------------------------------------------- saved virtual collections
-- A saved collection is a name and the Sources-page filter params it stands for: a live view over source_images,
-- never a copy of any row. The built-in collections stay in the admin code; these are the ones an admin saves.
create table if not exists public.source_collections (
  id uuid primary key default gen_random_uuid(),
  label text not null check (char_length(btrim(label)) between 1 and 60),
  hint text not null default '' check (char_length(hint) <= 200),
  params jsonb not null default '{}' check (jsonb_typeof(params) = 'object'),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create unique index if not exists source_collections_label_idx on public.source_collections (lower(btrim(label)));
alter table public.source_collections enable row level security;
create policy "admins manage source collections" on public.source_collections for all to authenticated
  using (public.is_admin()) with check (public.is_admin());
