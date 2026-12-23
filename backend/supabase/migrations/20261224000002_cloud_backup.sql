-- Cloud backup for a sync account (20261224000001): opt-in on the phone, and switched off here until the owner turns
-- it on with settings.cloud_backup.enabled. The switch stops new uploads and backups; restoring and deleting always work.
--
-- A backup is a manifest (sticker names, tags and packs) plus the files it needs. Files are stored once per content
-- hash and account, at <account>/<sha256>.webp in the private bucket "backups". Discover stickers are only named in the
-- manifest, never copied. The phone leaves its private vault out before it calls anything here (CloudBackup.plan).
-- Files are not end-to-end encrypted: whoever runs this project can open them, and the app says so.
--
-- Limits: mb_per_account and mb_total (the free plan holds 1 GB for everything, Discover's own files included).
-- A phone reserves at most 50 files at a time and must upload them before it can reserve more, so it cannot promise
-- small files and send big ones for long: real sizes are read back from Storage and counted.
--
-- Storage files are removed through the Storage API, never by SQL. When an account goes while files are still there,
-- their rows stay with account_id null: they count towards mb_total until a service job deletes the files.

insert into public.settings(key, value)
  values ('cloud_backup', '{"enabled": false, "mb_per_account": 50, "mb_total": 500}')
  on conflict (key) do nothing;

create table public.backup_files (
  path text primary key,
  account_id uuid references public.sync_accounts(id) on delete set null,
  sha256 text not null check (sha256 ~ '^[0-9a-f]{64}$'),
  bytes int not null check (bytes between 1 and 500000),
  reserved_at timestamptz not null default now()
);
create index backup_files_account on public.backup_files(account_id);

create table public.cloud_backups (
  id uuid primary key default gen_random_uuid(),
  account_id uuid not null references public.sync_accounts(id) on delete cascade,
  made_by uuid not null,                         -- the phone's anonymous sign-in, to say "this phone"
  made_at timestamptz not null default now(),
  manifest jsonb not null check (jsonb_typeof(manifest->'stickers') = 'array' and jsonb_typeof(manifest->'packs') = 'array'),
  files text[] not null,                         -- hashes the manifest needs from the bucket
  bytes int not null check (bytes between 1 and 3000000)
);
create index cloud_backups_account on public.cloud_backups(account_id, made_at desc);

alter table public.backup_files enable row level security;
alter table public.cloud_backups enable row level security;
-- No policies and no grants: only the functions below read or write these.
revoke all on public.backup_files, public.cloud_backups from public, anon, authenticated, service_role;

create function public.backup_setting(p_key text) returns text
language sql stable security definer set search_path = '' as $$
  select value->>p_key from public.settings where key = 'cloud_backup'
$$;
revoke all on function public.backup_setting(text) from public, anon, authenticated, service_role;

create function public.backup_file_exists(p_path text) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from storage.objects o where o.bucket_id = 'backups' and o.name = p_path)
$$;
revoke all on function public.backup_file_exists(text) from public, anon, authenticated, service_role;

create function public.backup_bytes(p_account uuid) returns bigint
language sql stable security definer set search_path = '' as $$
  select coalesce((select sum(bytes) from public.backup_files where account_id = p_account), 0)
       + coalesce((select sum(bytes) from public.cloud_backups where account_id = p_account), 0)
$$;
revoke all on function public.backup_bytes(uuid) from public, anon, authenticated, service_role;

-- Counts what really arrived, then refuses when the account or the project is over its limit. Callers hold the lock.
create function public.check_backup_limits(p_account uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
  update public.backup_files f set bytes = least(500000, (o.metadata->>'size')::numeric)::int
    from storage.objects o
   where f.account_id = p_account and o.bucket_id = 'backups' and o.name = f.path
     and (o.metadata->>'size')::numeric > f.bytes;
  if public.backup_bytes(p_account) > coalesce(public.backup_setting('mb_per_account')::numeric, 50) * 1000000 then
    raise exception 'backup quota';
  end if;
  if (select coalesce(sum(bytes), 0) from public.backup_files) + (select coalesce(sum(bytes), 0) from public.cloud_backups)
      > coalesce(public.backup_setting('mb_total')::numeric, 500) * 1000000 then
    raise exception 'backup space full';
  end if;
end $$;
revoke all on function public.check_backup_limits(uuid) from public, anon, authenticated, service_role;

-- The caller's account, or an error when sync is off or (for writes) the switch is off. Takes the one backup lock.
create function public.backup_account(p_write boolean) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  acc uuid := public.sync_account();
begin
  if acc is null then raise exception 'sync is off'; end if;
  if p_write then
    if not coalesce(public.backup_setting('enabled')::boolean, false) then raise exception 'backup is off'; end if;
    perform pg_advisory_xact_lock(hashtextextended('cloud_backup', 0));
  end if;
  return acc;
end $$;
revoke all on function public.backup_account(boolean) from public, anon, authenticated, service_role;

create function public.backup_state() returns jsonb
language sql stable security definer set search_path = '' as $$
  select jsonb_build_object(
    'enabled', coalesce(public.backup_setting('enabled')::boolean, false),
    'used', public.backup_bytes(public.sync_account()),
    'limit', (coalesce(public.backup_setting('mb_per_account')::numeric, 50) * 1000000)::bigint,
    'backups', coalesce((
      select jsonb_agg(jsonb_build_object('id', b.id, 'made_at', b.made_at, 'mine', b.made_by = auth.uid(),
               'stickers', jsonb_array_length(b.manifest->'stickers'), 'packs', jsonb_array_length(b.manifest->'packs'))
             order by b.made_at desc)
        from public.cloud_backups b where b.account_id = public.sync_account()), '[]'::jsonb))
$$;

-- Which of these files the bucket does not hold yet. This is what lets a cut-off backup carry on where it stopped.
create function public.missing_backup_files(p_hashes text[]) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
  acc uuid := public.backup_account(false);
begin
  if cardinality(p_hashes) > 20000 then raise exception 'too many files'; end if;
  return (select coalesce(jsonb_agg(h order by n), '[]'::jsonb) from unnest(p_hashes) with ordinality t(h, n)
           where not public.backup_file_exists(acc::text || '/' || h || '.webp')
              or not exists (select 1 from public.backup_files f where f.path = acc::text || '/' || h || '.webp'));
end $$;

-- [{"sha256": hash, "bytes": size}], at most 50. Earlier reservations that never arrived are dropped first.
create function public.reserve_backup_files(p_files jsonb) returns void
language plpgsql security definer set search_path = '' as $$
declare
  acc uuid := public.backup_account(true);
begin
  if jsonb_typeof(p_files) is distinct from 'array' or jsonb_array_length(p_files) > 50 then
    raise exception 'too many files';
  end if;
  delete from public.backup_files f where f.account_id = acc and not public.backup_file_exists(f.path);
  insert into public.backup_files(path, account_id, sha256, bytes)
    select distinct on (e->>'sha256') acc::text || '/' || (e->>'sha256') || '.webp', acc, e->>'sha256', (e->>'bytes')::int
      from jsonb_array_elements(p_files) e
    on conflict (path) do update set reserved_at = now();
  perform public.check_backup_limits(acc);
end $$;

-- Makes the backup, once every file it needs is there. Keeps the newest 3 of each phone and 10 in all.
create function public.save_backup(p_manifest jsonb, p_files text[]) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  acc uuid := public.backup_account(true);
  made uuid;
begin
  if exists (select 1 from public.cloud_backups where made_by = auth.uid() and made_at > now() - interval '1 minute') then
    raise exception 'backup too soon';
  end if;
  if exists (select 1 from unnest(p_files) h where not public.backup_file_exists(acc::text || '/' || h || '.webp')
      or not exists (select 1 from public.backup_files f where f.path = acc::text || '/' || h || '.webp')) then
    raise exception 'missing files';
  end if;
  insert into public.cloud_backups(account_id, made_by, manifest, files, bytes)
    values (acc, auth.uid(), p_manifest, p_files, octet_length(p_manifest::text)) returning id into made;
  delete from public.cloud_backups b using (
    select id, row_number() over (partition by made_by order by made_at desc, id) as of_phone,
           row_number() over (order by made_at desc, id) as of_all
      from public.cloud_backups where account_id = acc) old
   where b.id = old.id and b.id <> made and (old.of_phone > 3 or old.of_all > 10);
  perform public.check_backup_limits(acc);
  return made;
end $$;

create function public.load_backup(p_id uuid) returns jsonb
language sql stable security definer set search_path = '' as $$
  select manifest from public.cloud_backups where id = p_id and account_id = public.sync_account()
$$;

create function public.delete_backup(p_id uuid) returns void
language sql security definer set search_path = '' as $$
  delete from public.cloud_backups where id = p_id and account_id = public.sync_account()
$$;

-- Paths the phone should remove through the Storage API: files no backup needs any more (an hour old, so another
-- phone's unfinished backup keeps its files), or with p_all every file of the account.
create function public.spare_backup_files(p_all boolean default false) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
  acc uuid := public.backup_account(false);
begin
  return (select coalesce(jsonb_agg(f.path), '[]'::jsonb) from public.backup_files f
           where f.account_id = acc and (p_all or (f.reserved_at < now() - interval '1 hour'
             and not exists (select 1 from public.cloud_backups b where b.account_id = acc and f.sha256 = any (b.files)))));
end $$;

-- Call after removing files: rows without a file stop counting towards the limits.
create function public.forget_backup_files() returns void
language plpgsql security definer set search_path = '' as $$
declare
  acc uuid := public.backup_account(false);
begin
  delete from public.backup_files f where f.account_id = acc and not public.backup_file_exists(f.path);
end $$;

create function public.sync_account_going() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  delete from public.backup_files f where f.account_id = old.id and not public.backup_file_exists(f.path);
  return old;
end $$;
revoke all on function public.sync_account_going() from public, anon, authenticated, service_role;
create trigger sync_accounts_going before delete on public.sync_accounts
  for each row execute function public.sync_account_going();

-- ---------------------------------------------------------------- storage
insert into storage.buckets(id, name, public, file_size_limit, allowed_mime_types)
  values ('backups', 'backups', false, 500000, array['image/webp']) on conflict (id) do nothing;

-- Used by the storage policies, so signed-in phones may run it; it only answers about the caller's own files.
create function public.my_backup_file(p_path text, p_write boolean) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.backup_files f where f.path = p_path and f.account_id = public.sync_account())
     and (not p_write or coalesce(public.backup_setting('enabled')::boolean, false))
$$;

create policy "upload reserved backup file" on storage.objects for insert to authenticated
  with check (bucket_id = 'backups' and public.my_backup_file(name, true));
create policy "read own backup file" on storage.objects for select to authenticated
  using (bucket_id = 'backups' and public.my_backup_file(name, false));
create policy "delete own backup file" on storage.objects for delete to authenticated
  using (bucket_id = 'backups' and public.my_backup_file(name, false));

revoke all on function public.backup_state(), public.missing_backup_files(text[]), public.reserve_backup_files(jsonb),
  public.save_backup(jsonb, text[]), public.load_backup(uuid), public.delete_backup(uuid),
  public.spare_backup_files(boolean), public.forget_backup_files(), public.my_backup_file(text, boolean)
  from public, anon, authenticated, service_role;
grant execute on function public.backup_state(), public.missing_backup_files(text[]), public.reserve_backup_files(jsonb),
  public.save_backup(jsonb, text[]), public.load_backup(uuid), public.delete_backup(uuid),
  public.spare_backup_files(boolean), public.forget_backup_files(), public.my_backup_file(text, boolean) to authenticated;
