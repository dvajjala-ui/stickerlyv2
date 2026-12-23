// Applies every migration, in order, to a real Postgres (PGlite, in-process) set up like a fresh Supabase project
// (roles, default grants, auth/storage stand-ins), then checks what the phones' anonymous key can and cannot see.
// Run: cd backend/supabase/test && npm ci && npm test
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { asAnon, project } from './project.mjs'

let n = 0
async function addSticker(db, status, extra = {}) {
  n += 1
  const row = {
    recipe: 'caption', kind: 'static', file_path: `test/${n}.webp`, sha256: n.toString(16).padStart(64, '0'),
    bytes: 1000, status, caption: `Chai pe charcha ${n}`, search_text: `chai pe charcha office ${n}`,
    published_at: status === 'published' ? new Date().toISOString() : null, ...extra,
  }
  const columns = Object.keys(row)
  const { rows } = await db.query(
    `insert into public.stickers (${columns.join(', ')}) values (${columns.map((_, i) => `$${i + 1}`).join(', ')}) returning id`,
    Object.values(row))
  return rows[0].id
}

test('every migration applies in order to a fresh project', async () => {
  const db = await project()
  const { rows } = await db.query(`select count(*)::int as n from information_schema.tables where table_schema = 'public'`)
  assert.ok(rows[0].n >= 12, `public tables: ${rows[0].n}`)
  const buckets = await db.query('select id, public from storage.buckets order by id')
  assert.deepEqual(buckets.rows, [{ id: 'backups', public: false }, { id: 'sources', public: false }, { id: 'stickers', public: true }, { id: 'submissions', public: false }])
  const gate = await db.query(`select value from public.settings where key = 'quality_gate'`)
  assert.equal(gate.rows[0].value.min_score, 60)
})

test('source catalog migration indexes existing provenance and analysis without changing eligibility', async () => {
  const hash = '1'.repeat(64)
  const db = await project({ name: '20261220000002_source_catalog_search.sql', seed: async (db) => {
    await db.query(`insert into public.source_images
      (sha256, storage_path, mime, bytes, site, status, author, language, topic_hint, analysis)
      values ($1, 'source.webp', 'image/webp', 100, 'upload', 'rejected', 'Sample Artist', 'hi', 'chai break', $2)`,
    [hash, JSON.stringify({ reply_context: 'Monday deadline', metadata: { search_words: ['office surprise'] } })])
  } })
  const { rows: [row] } = await db.query('select status, search_text from public.source_images where sha256 = $1', [hash])
  assert.equal(row.status, 'rejected')
  for (const phrase of ['chai break', 'Sample Artist', 'Monday deadline', 'office surprise']) {
    assert.ok(row.search_text.includes(phrase))
  }
  assert.deepEqual(await asAnon(db, 'select search_text from public.source_images where sha256 = $1', [hash]), [])
  await db.close()
})

test('source facets migration indexes reaction, subject, region and content labels without changing eligibility', async () => {
  const hash = '2'.repeat(64)
  const db = await project({ name: '20261220000006_source_facets_search.sql', seed: async (db) => {
    await db.query(`insert into public.source_images
      (sha256, storage_path, mime, bytes, site, status, analysis)
      values ($1, 'facets.webp', 'image/webp', 100, 'upload', 'analyzed', $2)`,
    [hash, JSON.stringify({ metadata: {
      reaction: 'facepalm', subject: ['man', 'office'], region: 'north_india', content_labels: ['savage', 'innuendo'],
    } })])
  } })
  const { rows: [row] } = await db.query('select status, search_text from public.source_images where sha256 = $1', [hash])
  assert.equal(row.status, 'analyzed') // a content label is descriptive; it never rejects or holds
  for (const word of ['facepalm', 'office', 'north_india', 'savage', 'innuendo']) {
    assert.ok(row.search_text.includes(word), `search_text should include ${word}`)
  }
  assert.deepEqual(await asAnon(db, 'select search_text from public.source_images where sha256 = $1', [hash]), [])
  await db.close()
})

test('private clip drafts cannot publish directly and only admins can promote copies', async () => {
  const db = await project()
  const admin = '00000000-0000-4000-8000-000000000053'
  const stranger = '00000000-0000-4000-8000-000000000054'
  const privatePath = `clip-review/${admin}.webp`
  const livePath = `reviewed-clip/${admin}.webp`
  const id = await addSticker(db, 'draft', { kind: 'animated', file_path: privatePath })
  assert.deepEqual(await asAnon(db, 'select id from public.discover_stickers where id = $1', [id]), [])
  await assert.rejects(db.query("update public.stickers set status = 'published' where id = $1", [id]), error => error.code === '23514')
  await db.query("insert into auth.users (id,email) values ($1,'admin@example.test')", [admin])
  await db.query("insert into public.admins (user_id,email) values ($1,'admin@example.test')", [admin])
  const store = (path) => db.query("insert into storage.objects (bucket_id,name) values ('stickers',$1)", [path])
  await db.exec('set role authenticated')
  await db.query("select set_config('request.jwt.claim.sub',$1,false)", [stranger])
  await assert.rejects(store(livePath), error => error.code === '42501')
  await db.query("select set_config('request.jwt.claim.sub',$1,false)", [admin])
  await assert.rejects(store(privatePath), error => error.code === '42501')
  await store(livePath)
  await db.query("update public.stickers set status = 'published', file_path = $1 where id = $2", [livePath, id])
  const deleted = await db.query('delete from storage.objects where name = $1 returning name', [livePath])
  assert.deepEqual(deleted.rows, [])
  const orphan = `reviewed-clip/${stranger}.webp`
  await store(orphan)
  assert.deepEqual((await db.query('delete from storage.objects where name = $1 returning name', [orphan])).rows, [{ name: orphan }])
  await db.exec('reset role')
  assert.deepEqual(await asAnon(db, 'select file_path from public.discover_stickers where id = $1', [id]), [{ file_path: livePath }])
  await db.close()
})

test('clip-review + no-animals migration rewrites owner settings and revives parked clips', async () => {
  const MIGRATION = '20261203000002_clip_review_and_no_animals.sql'
  const db = await project({ name: MIGRATION, seed: async (db) => {
    // A live database as it looked before this migration: an owner-edited recipes row (clips off), the
    // categories row still listing animals, a GIF source parked while clips were paused, and an unrelated
    // rejected source that must stay rejected.
    await db.query(`update public.settings set value = '{"motion": true, "clip": false}' where key = 'recipes'`)
    const parked = 'a'.repeat(64), other = 'b'.repeat(64)
    await db.query(`insert into public.source_images (sha256, storage_path, mime, bytes, site, status, last_error)
      values ($1, 'sources/a.gif', 'image/gif', 100, 'imgur', 'rejected', 'animated_paused'),
             ($2, 'sources/b.jpg', 'image/jpeg', 100, 'imgur', 'rejected', 'policy:explicit_image')`, [parked, other])
  } })
  const recipes = await db.query(`select value from public.settings where key = 'recipes'`)
  assert.deepEqual(recipes.rows[0].value, { motion: false, clip: true, clip_review: 'auto' })
  const categories = await db.query(`select value->'enabled' as enabled from public.settings where key = 'categories'`)
  const enabled = categories.rows[0].enabled
  assert.ok(!enabled.includes('animals'), 'animals is removed')
  assert.deepEqual(enabled.slice(0, 3), ['reactions', 'funny', 'hinglish'], 'the remaining order is kept')
  assert.equal(enabled.length, 14)
  const revived = await db.query(`select status, last_error, attempts, locked_until from public.source_images where sha256 = $1`, ['a'.repeat(64)])
  assert.deepEqual(revived.rows[0], { status: 'screened', last_error: null, attempts: 0, locked_until: null })
  const untouched = await db.query(`select status, last_error from public.source_images where sha256 = $1`, ['b'.repeat(64)])
  assert.deepEqual(untouched.rows[0], { status: 'rejected', last_error: 'policy:explicit_image' })
  await db.close()
})

test('the anonymous key sees published stickers only (views, search, table)', async () => {
  const db = await project()
  const published = await addSticker(db, 'published')
  await addSticker(db, 'held', { quality_score: 41, quality_reasons: ['blurry'] })
  await addSticker(db, 'draft')
  await addSticker(db, 'published', { rating: 'adult' })
  const feed = await asAnon(db, `select id from public.discover_stickers where rating = 'general'`)
  assert.deepEqual(feed.map((r) => r.id), [published])
  const search = await asAnon(db, `select id from public.search_stickers('chai', false, 60)`)
  assert.deepEqual(search.map((r) => r.id), [published])
  const table = await asAnon(db, `select status from public.stickers`)
  assert.ok(table.every((r) => r.status === 'published'), JSON.stringify(table))
  assert.equal(table.length, 2, 'general + adult published rows; held and draft stay hidden')
})

test('held is a valid status and the gate columns are checked', async () => {
  const db = await project()
  await addSticker(db, 'held', { quality_score: 55, quality_reasons: ['caption_low_contrast'], render_phash: '0123456789abcdef' })
  await assert.rejects(addSticker(db, 'bogus'), /stickers_status_check/)
  await assert.rejects(addSticker(db, 'held', { quality_score: 101 }), /check/)
  await assert.rejects(addSticker(db, 'held', { render_phash: 'not-a-hash' }), /check/)
})

test('pack counts and versions only count published stickers', async () => {
  const db = await project()
  const { rows } = await db.query(`insert into public.packs (title, kind, status) values ('Office Ke Dukh', 'static', 'published') returning id, version`)
  const pack = rows[0]
  const items = [await addSticker(db, 'published'), await addSticker(db, 'held'), await addSticker(db, 'published')]
  for (const [i, id] of items.entries()) {
    await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [pack.id, id, i])
  }
  const after = await db.query('select sticker_count, version from public.packs where id = $1', [pack.id])
  assert.equal(after.rows[0].sticker_count, 2)
  assert.ok(after.rows[0].version > pack.version)
  // Fewer than 3 published stickers: phones don't see the pack yet.
  const visible = await asAnon(db, 'select id from public.discover_packs')
  assert.deepEqual(visible, [])
  const inPack = await asAnon(db, 'select id from public.discover_pack_stickers($1)', [pack.id])
  assert.equal(inPack.length, 2)
})

test('pack stickers never leak a different rating (W2 guard)', async () => {
  const db = await project()
  const { rows } = await db.query(
    `insert into public.packs (title, kind, status, rating) values ('Office Ke Dukh', 'static', 'published', 'general') returning id`)
  const pack = rows[0]
  const general = await addSticker(db, 'published')
  const adult = await addSticker(db, 'published', { rating: 'adult' })
  for (const [i, id] of [general, adult].entries()) {
    await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [pack.id, id, i])
  }
  const inPack = await asAnon(db, 'select id from public.discover_pack_stickers($1)', [pack.id])
  assert.deepEqual(inPack.map((r) => r.id), [general], 'adult sticker must not be served through a general pack')
})

// ---------------------------------------------------------------- community moderation (20261204000001)

// The app files a report with the anon key through report_content. `ip` stands in for the address the API gateway
// forwards in request.headers; null = a report with no identity at all.
async function reportAs(db, ip, type, id, reason = 'other') {
  await db.query("select set_config('request.headers', $1, false)", [ip ? JSON.stringify({ 'x-forwarded-for': `${ip}, 10.9.9.9` }) : ''])
  return asAnon(db, 'select public.report_content($1, $2, $3, $4)', [type, id, reason, ''])
}

async function makeAdmin(db, id) {
  await db.query("insert into auth.users (id, email) values ($1, 'mod@example.test') on conflict do nothing", [id])
  await db.query("insert into public.admins (user_id, email) values ($1, 'mod@example.test') on conflict do nothing", [id])
}

async function asUser(db, uid, sql, params = []) {
  await db.exec('set role authenticated')
  await db.query("select set_config('request.jwt.claim.sub', $1, false)", [uid])
  try {
    return (await db.query(sql, params)).rows
  } finally {
    await db.query("select set_config('request.jwt.claim.sub', '', false)")
    await db.exec('reset role')
  }
}

const visibleSticker = async (db, id) => ({
  feed: (await asAnon(db, 'select id from public.discover_stickers where id = $1', [id])).length,
  search: (await asAnon(db, `select id from public.search_stickers('chai', true, 200) where id = $1`, [id])).length,
  table: (await asAnon(db, 'select id from public.stickers where id = $1', [id])).length,
})

test('moderation: at a threshold of 5, 4 reporters keep a sticker up, the 5th distinct one hides it, repeats count once', async () => {
  const db = await project()
  const setting = await db.query(`select value from public.settings where key = 'moderation'`)
  assert.deepEqual(setting.rows[0].value, { auto_hide_reports: 3 }, 'the default since 9 Dec')
  // Counting is easier to see with room for repeats: this test sets the old default, 5.
  await db.query(`update public.settings set value = '{"auto_hide_reports": 5}' where key = 'moderation'`)
  const id = await addSticker(db, 'published')
  const other = await addSticker(db, 'published')
  const { rows: [pack] } = await db.query(`insert into public.packs (title, kind, status) values ('Chai Time', 'static', 'published') returning id`)
  for (const [i, sid] of [id, other, await addSticker(db, 'published'), await addSticker(db, 'published')].entries()) {
    await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [pack.id, sid, i])
  }

  for (const ip of ['203.0.113.1', '203.0.113.2', '203.0.113.3', '203.0.113.4']) await reportAs(db, ip, 'sticker', id, 'copyright')
  // The same four people again, and one of them five more times: still four reporters.
  for (const ip of ['203.0.113.1', '203.0.113.2', '203.0.113.3', '203.0.113.4', '203.0.113.1', '203.0.113.1', '203.0.113.1']) {
    await reportAs(db, ip, 'sticker', id)
  }
  assert.deepEqual(await visibleSticker(db, id), { feed: 1, search: 1, table: 1 }, '4 distinct reporters: still public')
  const { rows: [before] } = await db.query('select status, hidden_reason from public.stickers where id = $1', [id])
  assert.deepEqual(before, { status: 'published', hidden_reason: null })

  await reportAs(db, '198.51.100.7', 'sticker', id, 'hate')
  assert.deepEqual(await visibleSticker(db, id), { feed: 0, search: 0, table: 0 }, '5th distinct reporter hides it everywhere')
  assert.equal((await asAnon(db, 'select id from public.discover_pack_stickers($1)', [pack.id])).length, 3)
  const { rows: [after] } = await db.query('select status, hidden_reason, hidden_at from public.stickers where id = $1', [id])
  assert.equal(after.status, 'hidden', 'unpublished, not deleted')
  assert.equal(after.hidden_reason, 'reports')
  assert.ok(after.hidden_at instanceof Date)
  assert.equal((await db.query('select sticker_count from public.packs where id = $1', [pack.id])).rows[0].sticker_count, 3)
  assert.deepEqual(await visibleSticker(db, other), { feed: 1, search: 1, table: 1 }, 'other stickers are untouched')

  // Reports stay open for the admin, carry an opaque hash (never the IP), and are not linkable across targets.
  const { rows: reports } = await db.query(`select reporter, status from public.reports where target_id = $1`, [id])
  assert.equal(reports.length, 12)
  assert.ok(reports.every((r) => r.status === 'open' && /^[0-9a-f]{64}$/.test(r.reporter)))
  assert.equal(new Set(reports.map((r) => r.reporter)).size, 5)
  await reportAs(db, '203.0.113.1', 'sticker', other)
  const { rows: [elsewhere] } = await db.query('select reporter from public.reports where target_id = $1', [other])
  assert.ok(!reports.some((r) => r.reporter === elsewhere.reporter), 'same person, other sticker: a different hash')
  // The phones' key can file reports but can't read them or the salt.
  assert.deepEqual(await asAnon(db, 'select id from public.reports'), [])
  await assert.rejects(asAnon(db, 'select salt from public.moderation_secret'), /permission denied/)
  await assert.rejects(asAnon(db, 'select public.reporter_key($1)', [id]), /permission denied/)
  await db.close()
})

test('moderation: reports with no reporter identity count once each; the threshold is a setting; packs hide too', async () => {
  const db = await project()
  await db.query(`update public.settings set value = '{"auto_hide_reports": 5}' where key = 'moderation'`)  // counts to the old default, 5
  const id = await addSticker(db, 'published')
  for (let i = 0; i < 4; i++) await reportAs(db, null, 'sticker', id)
  assert.equal((await visibleSticker(db, id)).feed, 1)
  await reportAs(db, null, 'sticker', id)
  assert.deepEqual(await visibleSticker(db, id), { feed: 0, search: 0, table: 0 })
  assert.equal((await db.query('select count(*)::int as n from public.reports where target_id = $1 and reporter is null', [id])).rows[0].n, 5)

  // Owner lowers the threshold to 3; a pack hides from discover_packs and its sticker list.
  await db.query(`update public.settings set value = '{"auto_hide_reports": 3}' where key = 'moderation'`)
  const { rows: [pack] } = await db.query(`insert into public.packs (title, kind, status) values ('Office Ke Dukh', 'static', 'published') returning id, version`)
  for (let i = 0; i < 3; i++) await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [pack.id, await addSticker(db, 'published'), i])
  assert.equal((await asAnon(db, 'select id from public.discover_packs where id = $1', [pack.id])).length, 1)
  await reportAs(db, '192.0.2.1', 'pack', pack.id)
  await reportAs(db, '192.0.2.2', 'pack', pack.id)
  assert.equal((await asAnon(db, 'select id from public.discover_packs where id = $1', [pack.id])).length, 1)
  await reportAs(db, '192.0.2.3', 'pack', pack.id)
  assert.deepEqual(await asAnon(db, 'select id from public.discover_packs where id = $1', [pack.id]), [])
  assert.deepEqual(await asAnon(db, 'select id from public.discover_pack_stickers($1)', [pack.id]), [])
  const { rows: [hidden] } = await db.query('select status, hidden_reason, version from public.packs where id = $1', [pack.id])
  assert.equal(hidden.status, 'hidden')
  assert.equal(hidden.hidden_reason, 'reports')
  assert.ok(hidden.version > pack.version, 'phones following the version see the change')

  // 0 switches auto-hide off; reports on a draft never publish or hide anything.
  await db.query(`update public.settings set value = '{"auto_hide_reports": 0}' where key = 'moderation'`)
  const keep = await addSticker(db, 'published')
  for (let i = 0; i < 8; i++) await reportAs(db, `192.0.2.${10 + i}`, 'sticker', keep)
  assert.equal((await visibleSticker(db, keep)).feed, 1)
  await db.query(`update public.settings set value = '{"auto_hide_reports": 2}' where key = 'moderation'`)
  const draft = await addSticker(db, 'draft')
  for (let i = 0; i < 3; i++) await reportAs(db, `192.0.2.${30 + i}`, 'sticker', draft)
  assert.equal((await db.query('select status from public.stickers where id = $1', [draft])).rows[0].status, 'draft')
  await assert.rejects(addSticker(db, 'hidden', { hidden_reason: 'x'.repeat(65) }), /check/)
  await db.close()
})

test('moderation (owner, 9 Dec): 3 distinct reporters hide by default, and content already reported 3 times is hidden', async () => {
  const seeded = {}
  const db = await project({
    name: '20261209000001_three_reports_hide.sql',
    seed: async (db) => {
      // Before the change the threshold was 5: three reports left a sticker and a pack up.
      seeded.three = await addSticker(db, 'published')
      seeded.two = await addSticker(db, 'published')
      const { rows: [pack] } = await db.query(`insert into public.packs (title, kind, status) values ('Bas Kar Bhai', 'static', 'published') returning id`)
      for (let i = 0; i < 3; i++) await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [pack.id, await addSticker(db, 'published'), i])
      seeded.pack = pack.id
      for (const ip of ['203.0.113.21', '203.0.113.22', '203.0.113.23']) await reportAs(db, ip, 'sticker', seeded.three)
      for (const ip of ['203.0.113.21', '203.0.113.22']) await reportAs(db, ip, 'sticker', seeded.two)
      for (const ip of ['203.0.113.31', '203.0.113.32', '203.0.113.33']) await reportAs(db, ip, 'pack', pack.id)
      assert.equal((await visibleSticker(db, seeded.three)).feed, 1, 'still up at the old threshold')
    },
  })
  assert.deepEqual((await db.query(`select value from public.settings where key = 'moderation'`)).rows[0].value, { auto_hide_reports: 3 })
  assert.deepEqual(await visibleSticker(db, seeded.three), { feed: 0, search: 0, table: 0 }, 'already had 3: hidden by the change')
  const { rows: [row] } = await db.query('select status, hidden_reason from public.stickers where id = $1', [seeded.three])
  assert.deepEqual(row, { status: 'hidden', hidden_reason: 'reports' }, 'hidden, not deleted')
  assert.deepEqual(await asAnon(db, 'select id from public.discover_packs where id = $1', [seeded.pack]), [])
  assert.equal((await visibleSticker(db, seeded.two)).feed, 1, 'two reporters: still up')
  // The third distinct reporter now hides it straight away.
  await reportAs(db, '203.0.113.29', 'sticker', seeded.two)
  assert.deepEqual(await visibleSticker(db, seeded.two), { feed: 0, search: 0, table: 0 })
  await db.close()

  // A number an admin chose on purpose is kept, and nothing is hidden early under it.
  let kept
  const chosen = await project({
    name: '20261209000001_three_reports_hide.sql',
    seed: async (db) => {
      await db.query(`update public.settings set value = '{"auto_hide_reports": 4}' where key = 'moderation'`)
      kept = await addSticker(db, 'published')
      for (const ip of ['203.0.113.41', '203.0.113.42', '203.0.113.43']) await reportAs(db, ip, 'sticker', kept)
    },
  })
  assert.deepEqual((await chosen.query(`select value from public.settings where key = 'moderation'`)).rows[0].value, { auto_hide_reports: 4 })
  assert.equal((await visibleSticker(chosen, kept)).feed, 1)
  assert.equal((await chosen.query('select public.moderation_threshold() as n')).rows[0].n, 4)
  await chosen.query(`delete from public.settings where key = 'moderation'`)
  assert.equal((await chosen.query('select public.moderation_threshold() as n')).rows[0].n, 3, 'no setting: 3')
  await chosen.close()
})

test('moderation: only an admin restores a hidden sticker or pack, and the report count starts again', async () => {
  const db = await project()
  await db.query(`update public.settings set value = '{"auto_hide_reports": 5}' where key = 'moderation'`)  // counts to the old default, 5
  const admin = '00000000-0000-4000-8000-000000000061'
  const stranger = '00000000-0000-4000-8000-000000000062'
  await makeAdmin(db, admin)
  const id = await addSticker(db, 'published')
  for (let i = 1; i <= 5; i++) await reportAs(db, `203.0.113.${i}`, 'sticker', id)
  assert.equal((await visibleSticker(db, id)).feed, 0)

  await assert.rejects(asAnon(db, `select public.restore_hidden('sticker', $1)`, [id]), /permission denied/)
  await assert.rejects(asUser(db, stranger, `select public.restore_hidden('sticker', $1)`, [id]), /not allowed/)
  const [restored] = await asUser(db, admin, `select public.restore_hidden('sticker', $1) as ok`, [id])
  assert.equal(restored.ok, true)
  assert.deepEqual(await visibleSticker(db, id), { feed: 1, search: 1, table: 1 })
  const { rows: [row] } = await db.query('select status, hidden_reason, hidden_at from public.stickers where id = $1', [id])
  assert.deepEqual(row, { status: 'published', hidden_reason: null, hidden_at: null })
  const { rows: statuses } = await db.query('select distinct status from public.reports where target_id = $1', [id])
  assert.deepEqual(statuses, [{ status: 'dismissed' }], 'the reports that hid it are dismissed')
  const [again] = await asUser(db, admin, `select public.restore_hidden('sticker', $1) as ok`, [id])
  assert.equal(again.ok, false, 'restoring twice changes nothing')

  // The same five people report again: it takes five fresh reports to hide it a second time.
  for (let i = 1; i <= 4; i++) await reportAs(db, `203.0.113.${i}`, 'sticker', id)
  assert.equal((await visibleSticker(db, id)).feed, 1)
  await reportAs(db, '203.0.113.5', 'sticker', id)
  assert.equal((await visibleSticker(db, id)).feed, 0)

  // A hidden item can still be taken down (fingerprint recorded), and is then not restorable.
  await asUser(db, admin, `select public.take_down('sticker', $1, 'report:copyright')`, [id])
  const [down] = await asUser(db, admin, `select public.restore_hidden('sticker', $1) as ok`, [id])
  assert.equal(down.ok, false)
  const { rows: [gone] } = await db.query('select status, hidden_reason from public.stickers where id = $1', [id])
  assert.deepEqual(gone, { status: 'taken_down', hidden_reason: null })
  assert.equal((await db.query('select count(*)::int as n from public.takedowns')).rows[0].n, 1)

  // Packs restore the same way.
  const { rows: [pack] } = await db.query(`insert into public.packs (title, kind, status) values ('Monday Mood', 'static', 'published') returning id`)
  for (let i = 0; i < 3; i++) await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [pack.id, await addSticker(db, 'published'), i])
  for (let i = 1; i <= 5; i++) await reportAs(db, `198.51.100.${i}`, 'pack', pack.id)
  assert.deepEqual(await asAnon(db, 'select id from public.discover_packs where id = $1', [pack.id]), [])
  await asUser(db, admin, `select public.restore_hidden('pack', $1)`, [pack.id])
  assert.equal((await asAnon(db, 'select id from public.discover_packs where id = $1', [pack.id])).length, 1)
  await assert.rejects(asUser(db, admin, `select public.restore_hidden('nope', $1)`, [pack.id]), /bad target/)

  // Republishing through the admin's ordinary bulk status change also clears the reports and the marks.
  const bulk = await addSticker(db, 'published')
  for (let i = 1; i <= 5; i++) await reportAs(db, `192.0.2.${i}`, 'sticker', bulk)
  await asUser(db, admin, `update public.stickers set status = 'published' where id = $1`, [bulk])
  const { rows: [back] } = await db.query('select status, hidden_reason from public.stickers where id = $1', [bulk])
  assert.deepEqual(back, { status: 'published', hidden_reason: null })
  assert.deepEqual((await db.query('select distinct status from public.reports where target_id = $1', [bulk])).rows, [{ status: 'dismissed' }])
  await reportAs(db, '192.0.2.1', 'sticker', bulk)
  assert.equal((await visibleSticker(db, bulk)).feed, 1, 'one new report does not re-hide it')
  await db.close()
})

test('collectors claim queued jobs one at a time and report progress', async () => {
  const db = await project()
  const queue = async (topics, sources, limit) => (await db.query(
    'insert into public.collection_queue (topics, sources, image_limit) values ($1, $2, $3) returning id', [topics, sources, limit])).rows[0].id
  const cats = await queue(['funny cat reaction'], ['pinterest', 'reddit'], 25)
  const office = await queue(['office meme'], ['flickr'], 25)
  const me = '11111111-1111-4111-8111-111111111111'
  const other = '22222222-2222-4222-8222-222222222222'
  const claim = async (worker, sources) => (await db.query('select * from public.claim_collection_job($1, $2)', [worker, sources])).rows

  const first = await claim(me, ['pinterest'])
  assert.equal(first.length, 1)
  assert.equal(first[0].id, cats, 'oldest job whose sources the collector supports')
  assert.equal(first[0].status, 'RUNNING')
  assert.deepEqual(await claim(me, ['pinterest']), [], 'a running job is not handed out twice')

  const progress = await db.query(`select * from public.report_collection_job($1, $2, 'VERIFIED_STORAGE', 25, 25)`, [me, cats])
  assert.equal(progress.rows[0].saved, 25)
  assert.equal(progress.rows[0].status, 'VERIFIED_STORAGE')
  const stranger = await db.query(`select * from public.report_collection_job($1, $2, 'FAILED', 0, 0)`, [other, cats])
  assert.equal(stranger.rows.length, 0, 'only the collector holding the job may report on it')
  await assert.rejects(db.query(`select * from public.report_collection_job($1, $2, 'QUEUED', 0, 0)`, [me, cats]), /bad collection status/)

  // A collector that went quiet for 15 minutes loses its job to the next one.
  assert.equal((await claim(other, ['flickr']))[0].id, office)
  await db.query(`update public.collection_queue set reported_at = now() - interval '20 minutes' where id = $1`, [office])
  const taken = await claim(me, ['flickr'])
  assert.equal(taken[0].id, office)
  assert.equal(taken[0].worker_id, me)
  assert.equal((await db.query(`select * from public.report_collection_job($1, $2, 'RUNNING', 3, 3)`, [other, office])).rows.length, 0)

  // Cancelled jobs are skipped; the phones' key can't touch the queue.
  const cancelled = await queue(['skip me'], ['reddit'], 5)
  await db.query('update public.collection_queue set cancel_requested = true where id = $1', [cancelled])
  assert.deepEqual(await claim(me, ['reddit']), [])
  await assert.rejects(asAnon(db, 'select * from public.claim_collection_job($1, $2)', [me, ['reddit']]), /permission denied/)
  assert.deepEqual(await asAnon(db, 'select id from public.collection_queue'), [])
  const settings = await db.query(`select value from public.settings where key = 'collect'`)
  assert.equal(settings.rows[0].value.enabled, false)
  const harvest = await db.query(`select value from public.settings where key = 'harvest'`)
  assert.equal(harvest.rows[0].value.enabled, true)
  assert.deepEqual(harvest.rows[0].value.sources, ['imgflip', 'openverse', 'wikimedia'])
})

test('Discover ranks stickers: words and the AI pick first, newer first among equals', async () => {
  const seeded = {}
  let m = 0
  const source = async (db, analysis) => {
    m += 1
    const { rows } = await db.query(`insert into public.source_images (sha256, storage_path, mime, bytes, site, status, analysis)
      values ($1, $2, 'image/jpeg', 100, 'openverse', 'used', $3) returning id`,
    [m.toString(16).padStart(64, 'c'), `sources/rank-${m}.jpg`, JSON.stringify(analysis)])
    return rows[0].id
  }
  const db = await project({
    name: '20261209000002_discover_rank.sql',
    seed: async (db) => {
      // Stickers made before the rank existed: the backfill reads their source's analysis.
      seeded.asFound = await addSticker(db, 'published', { recipe: 'direct', caption: null,
        source_id: await source(db, { best_recipe: 'skip', sticker_score: 5, has_text: false }) })
      seeded.meme = await addSticker(db, 'published', { recipe: 'direct', caption: null,
        source_id: await source(db, { best_recipe: 'direct', sticker_score: 7, has_text: true }) })
      seeded.captioned = await addSticker(db, 'published', { recipe: 'caption',
        source_id: await source(db, { best_recipe: 'caption', sticker_score: 8, has_text: false }) })
      seeded.lowScore = await addSticker(db, 'published', { recipe: 'direct', caption: null,
        source_id: await source(db, { best_recipe: 'direct', sticker_score: 2, has_text: false }) })
      seeded.noScore = await addSticker(db, 'published', { recipe: 'caption', source_id: await source(db, { best_recipe: 'caption' }) })
      seeded.noSource = await addSticker(db, 'published')
    },
  })
  const rank = async (id) => (await db.query('select rank from public.stickers where id = $1', [id])).rows[0].rank
  assert.equal(await rank(seeded.asFound), 5, 'used as found after a skip: the score alone')
  assert.equal(await rank(seeded.meme), 27, 'words in the picture, and the AI picked it')
  assert.equal(await rank(seeded.captioned), 28, 'our caption, and the AI picked it')
  assert.equal(await rank(seeded.lowScore), 2, 'a score below 3 is no AI pick')
  assert.equal(await rank(seeded.noScore), null, 'no score to read: the view counts it as 15')
  assert.equal(await rank(seeded.noSource), null)

  // feed_score = rank + 10 on the day of publishing, one less each day after; no rank counts as 15.
  const daysAgo = (d) => new Date(Date.now() - d * 86400e3).toISOString()
  const older = await addSticker(db, 'published', { rank: 20, published_at: daysAgo(3.5) })
  const fresh = await addSticker(db, 'published', { rank: 5 })
  const stale = await addSticker(db, 'published', { rank: 12, published_at: daysAgo(40) })
  const rows = await asAnon(db, `select id, feed_score from public.discover_stickers where id = any($1)
    order by feed_score desc, published_at desc, id desc`, [[older, fresh, stale, seeded.noSource, seeded.captioned]])
  assert.deepEqual(rows.map((r) => [r.id, r.feed_score]),
    [[seeded.captioned, 38], [older, 27], [seeded.noSource, 25], [fresh, 15], [stale, 12]])
  // Drafts still never reach the view, whatever their rank.
  const draft = await addSticker(db, 'draft', { rank: 30 })
  assert.deepEqual(await asAnon(db, 'select id from public.discover_stickers where id = $1', [draft]), [])
})

// ---------------------------------------------------------------- trending (20261209000003)

// A phone counts a use with the anon key through count_sticker_use; `ip` stands in for the forwarded address.
async function useAs(db, ip, id, kind = 'save') {
  await db.query("select set_config('request.headers', $1, false)", [ip ? JSON.stringify({ 'x-forwarded-for': `${ip}, 10.9.9.9` }) : ''])
  return asAnon(db, 'select public.count_sticker_use($1, $2)', [id, kind])
}

test('Trending counts each caller once per sticker a day, keeps no address, and lifts the sticker in Discover', async () => {
  const db = await project()
  const popular = await addSticker(db, 'published', { rank: 10 })
  const quiet = await addSticker(db, 'published', { rank: 10 })
  const draft = await addSticker(db, 'draft')
  for (const ip of ['198.51.100.1', '198.51.100.2', '198.51.100.3']) await useAs(db, ip, popular, 'save')
  await useAs(db, '198.51.100.1', popular, 'save') // the same caller again the same day: not counted twice
  await useAs(db, '198.51.100.1', popular, 'share') // another kind gets its own row, but it is the same person
  await useAs(db, '198.51.100.9', draft, 'whatsapp') // drafts are never counted
  await useAs(db, null, quiet, 'save') // no address to tell callers apart: not counted
  await assert.rejects(useAs(db, '198.51.100.4', popular, 'like'), /bad kind/)

  // Phones can't read or write the table directly, nor refresh the counts.
  await assert.rejects(asAnon(db, 'select * from public.sticker_uses'), /permission denied/)
  await assert.rejects(asAnon(db, "insert into public.sticker_uses (sticker_id, kind, who) values ($1, 'save', 'x')", [quiet]), /permission denied/)
  await assert.rejects(asAnon(db, 'select public.refresh_sticker_uses()'), /permission denied/)
  const rows = (await db.query('select sticker_id, kind, who from public.sticker_uses')).rows
  assert.equal(rows.length, 4, '3 saves and 1 share')
  assert.ok(rows.every((r) => /^[0-9a-f]{64}$/.test(r.who)), 'only a hash is kept')
  assert.ok(!JSON.stringify(rows).includes('198.51.100'), 'no address is stored')

  // Rows older than 30 days go; a count is the distinct callers of the last 7 days.
  await db.query(`insert into public.sticker_uses (sticker_id, day, kind, who)
    values ($1, current_date - 3, 'save', 'earlier-this-week'), ($1, current_date - 40, 'save', 'too-old')`, [quiet])
  assert.equal((await db.query('select public.refresh_sticker_uses() as n')).rows[0].n, 2, 'two stickers changed')
  const uses = async (id) => (await db.query('select uses_7d from public.stickers where id = $1', [id])).rows[0].uses_7d
  assert.equal(await uses(popular), 3, 'three callers; the one who saved and shared counts once')
  assert.equal(await uses(quiet), 1)
  assert.equal(await uses(draft), 0)
  assert.equal((await db.query("select count(*)::int as n from public.sticker_uses where who = 'too-old'")).rows[0].n, 0)
  assert.equal((await db.query('select public.refresh_sticker_uses() as n')).rows[0].n, 0, 'an unchanged count is not rewritten')

  // feed_score = rank 10 + 10 fresh + 4 per doubling of uses (3 uses: 8, 1 use: 4).
  const feed = await asAnon(db, `select id, feed_score, uses_7d from public.discover_stickers where id = any($1)
    order by feed_score desc`, [[popular, quiet]])
  assert.deepEqual(feed.map((r) => [r.id, r.feed_score, r.uses_7d]), [[popular, 28, 3], [quiet, 24, 1]])
})
