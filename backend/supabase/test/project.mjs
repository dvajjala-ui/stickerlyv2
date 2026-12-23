// A fresh Supabase-like project for the tests: a real Postgres (PGlite, in-process) with the roles, default grants
// and auth/storage stand-ins Supabase provides, then every migration applied in order.
import assert from 'node:assert/strict'
import { readdirSync, readFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { PGlite } from '@electric-sql/pglite'
import { pg_trgm } from '@electric-sql/pglite/contrib/pg_trgm'
import { pgcrypto } from '@electric-sql/pglite/contrib/pgcrypto'
import { vector } from '@electric-sql/pglite-pgvector'

export const migrations = join(dirname(fileURLToPath(import.meta.url)), '..', 'migrations')

// What Supabase provides before our migrations run (simplified to what they rely on).
const SUPABASE = `
create role anon nologin;
create role authenticated nologin;
create role service_role nologin bypassrls;
grant usage on schema public to anon, authenticated, service_role;
alter default privileges in schema public grant all on tables to anon, authenticated, service_role;
alter default privileges in schema public grant all on functions to anon, authenticated, service_role;
alter default privileges in schema public grant all on sequences to anon, authenticated, service_role;
create schema auth;
create table auth.users (id uuid primary key, email text);
create function auth.uid() returns uuid language sql stable as
  $$ select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid $$;
create function auth.role() returns text language sql stable as
  $$ select coalesce(nullif(current_setting('request.jwt.claim.role', true), ''), current_user::text) $$;
grant usage on schema auth to anon, authenticated, service_role;
grant execute on all functions in schema auth to anon, authenticated, service_role;
create schema storage;
create table storage.buckets (id text primary key, name text not null, public boolean default false,
  file_size_limit bigint, allowed_mime_types text[]);
create table storage.objects (id uuid primary key default gen_random_uuid(), bucket_id text references storage.buckets(id),
  name text, owner uuid, metadata jsonb);
alter table storage.objects enable row level security;
grant usage on schema storage to authenticated;
grant select, insert, delete on storage.objects to authenticated;
`

export async function project(beforeFile) {
  // beforeFile = { name, seed }: run seed(db) just before the migration called `name` applies, so a test can
  // set up owner-edited rows the way a live database would look when that migration lands.
  const db = new PGlite({ extensions: { pg_trgm, pgcrypto, vector } })
  await db.exec(SUPABASE)
  const files = readdirSync(migrations).filter((f) => f.endsWith('.sql')).sort()
  assert.ok(files.length >= 3, 'expected the core, pack-version and quality-gate migrations')
  for (const file of files) {
    if (beforeFile && file === beforeFile.name) await beforeFile.seed(db)
    try {
      await db.exec(readFileSync(join(migrations, file), 'utf8'))
    } catch (error) {
      throw new Error(`${file}: ${error.message}`)
    }
  }
  return db
}

export async function asAnon(db, sql, params = []) {
  await db.exec('set role anon')
  try {
    return (await db.query(sql, params)).rows
  } finally {
    await db.exec('reset role')
  }
}
