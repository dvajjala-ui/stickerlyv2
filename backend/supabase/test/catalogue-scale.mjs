// Run from this directory: node catalogue-scale.mjs 10000
// Uses the real catalogue migrations with generated rows in an in-memory database.
import assert from 'node:assert/strict'
import { performance } from 'node:perf_hooks'
import { asAnon, project } from './project.mjs'

const count = Number(process.argv[2] ?? 10_000)
assert.ok(Number.isSafeInteger(count) && count >= 150 && count <= 250_000, 'Use 150 to 250000 rows in this local harness')

const db = await project()
try {
  const started = performance.now()
  await db.query(`
    insert into public.stickers
      (id, recipe, kind, rating, category, status, caption, tags, bytes, file_path, sha256, published_at)
    select
      ('00000000-0000-4000-8000-' || lpad(n::text, 12, '0'))::uuid,
      'direct', case when (n - 1) / 15 % 5 = 0 then 'animated' else 'static' end,
      case when (n - 1) / 15 % 20 = 1 then 'adult' else 'general' end,
      (array['reactions', 'office', 'couples', 'films', 'funny'])[(n % 5) + 1],
      'published',
      case when n % 11 = 0 then 'chai break' when n % 137 = 0 then 'nukkad' else 'arre wah' end
        || ' ' || n,
      array['hinglish', 'reaction'],
      case when (n - 1) / 15 % 5 = 0 then 250000 else 45000 end,
      'scale/' || n || '.webp', lpad(to_hex(n), 64, '0'),
      '2026-12-01'::timestamptz + n * interval '1 second'
    from generate_series(1, $1::int) as generated(n)`, [count])
  await db.query(`
    insert into public.packs (id, title, kind, rating, status, sticker_count, cover_sticker_id, published_at)
    select ('10000000-0000-4000-8000-' || lpad(n::text, 12, '0'))::uuid, 'Reactions ' || n,
      case when (n - 1) % 5 = 0 then 'animated' else 'static' end,
      case when (n - 1) % 20 = 1 then 'adult' else 'general' end, 'published', 15,
      ('00000000-0000-4000-8000-' || lpad((((n - 1) * 15) + 1)::text, 12, '0'))::uuid,
      '2026-12-01'::timestamptz + n * interval '1 second'
    from generate_series(1, $1::int / 15) as generated(n)`, [count])
  // Pack counts and covers are precomputed above. Skip the per-edit rollups during fixture creation only.
  await db.exec('alter table public.pack_items disable trigger user')
  await db.query(`
    insert into public.pack_items (pack_id, sticker_id, position)
    select ('10000000-0000-4000-8000-' || lpad((((n - 1) / 15) + 1)::text, 12, '0'))::uuid,
      ('00000000-0000-4000-8000-' || lpad(n::text, 12, '0'))::uuid, (n - 1) % 15
    from generate_series(1, ($1::int / 15) * 15) as generated(n)`, [count])
  await db.exec('alter table public.pack_items enable trigger user')
  await db.exec('analyze public.stickers; analyze public.packs; analyze public.pack_items')
  const seedSeconds = (performance.now() - started) / 1000
  const { rows: relations } = await db.query(`
    select name, pg_total_relation_size(name::regclass)::float8 as bytes
    from unnest(array['public.stickers', 'public.packs', 'public.pack_items']) as name`)
  const queries = [
    ['feed', "select id from public.discover_stickers where rating = 'general' order by published_at desc, id limit 40", []],
    ['common search', 'select id from public.search_stickers_v2($1)', ['chai']],
    ['Hindi search', 'select id from public.search_stickers_v2($1)', ['चाय']],
    ['rare search', 'select id from public.search_stickers_v2($1)', ['nukkad']],
    ['no results', 'select id from public.search_stickers_v2($1)', ['zzzzqqqq']],
    ['pack search', 'select id from public.search_packs($1)', ['chai']],
  ]
  const timings = []
  for (const [name, sql, params] of queries) {
    const hits = await asAnon(db, sql, params)
    assert.equal(hits.length > 0, name !== 'no results', name)
    assert.equal(new Set(hits.map(({ id }) => id)).size, hits.length, name)
    const samples = []
    for (let trial = 0; trial < 5; trial += 1) {
      const start = performance.now()
      await asAnon(db, sql, params)
      samples.push(performance.now() - start)
    }
    samples.sort((a, b) => a - b)
    timings.push({ name, results: hits.length, medianMs: Math.round(samples[2]), maxMs: Math.round(samples[4]) })
  }
  console.log(JSON.stringify({ stickers: count, packs: Math.floor(count / 15), seedSeconds, relations, timings }, null, 2))
} finally {
  await db.close()
}
