// 20261223000001_source_catalog_records.sql: intake records for every source, saved collections, facet indexes.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { asAnon, project } from './project.mjs'

const ADMIN = '00000000-0000-4000-8000-0000000000a1'
const STRANGER = '00000000-0000-4000-8000-0000000000a2'

async function addSource(db, sha, extra = {}) {
  const row = { sha256: sha, storage_path: `upload/${sha.slice(0, 2)}/${sha}.webp`, mime: 'image/webp', bytes: 100,
    site: 'upload', collector: 'admin', ...extra }
  const columns = Object.keys(row)
  const { rows } = await db.query(
    `insert into public.source_images (${columns.join(', ')}) values (${columns.map((_, i) => `$${i + 1}`).join(', ')}) returning id`,
    Object.values(row))
  return rows[0].id
}

async function as(db, uid, sql, params = []) {
  await db.exec(`reset role; set request.jwt.claim.sub = '${uid}'; set role authenticated`)
  try {
    return (await db.query(sql, params)).rows
  } finally {
    await db.exec('reset role')
  }
}

async function withAdmin() {
  const old = 'a'.repeat(64)
  const db = await project({ name: '20261223000001_source_catalog_records.sql', seed: (db) => addSource(db, old, {
    site: 'pinterest', collector: 'handnavigate', page_url: 'https://example.test/pin/1', author: 'Sample Artist',
  }) })
  await db.query("insert into auth.users (id, email) values ($1, 'admin@example.test')", [ADMIN])
  await db.query("insert into public.admins (user_id, email) values ($1, 'admin@example.test')", [ADMIN])
  return { db, old }
}

test('every source gets an intake record, existing ones backfilled, and it outlives edits and deletion', async () => {
  const { db, old } = await withAdmin()
  const backfilled = await db.query('select site, collector, page_url, author, storage_path from public.source_intake_records where sha256 = $1', [old])
  assert.deepEqual(backfilled.rows, [{ site: 'pinterest', collector: 'handnavigate', page_url: 'https://example.test/pin/1',
    author: 'Sample Artist', storage_path: `upload/aa/${old}` + '.webp' }])

  const sha = 'b'.repeat(64)
  const id = await addSource(db, sha, { topic_hint: 'chai break', license: 'CC BY 4.0' })
  await db.query("update public.source_images set status = 'taken_down', author = 'changed', topic_hint = null where id = $1", [id])
  let { rows: [rec] } = await db.query('select source_id, topic_hint, license, author from public.source_intake_records where sha256 = $1', [sha])
  assert.deepEqual(rec, { source_id: id, topic_hint: 'chai break', license: 'CC BY 4.0', author: null })

  await db.query('delete from public.source_images where id = $1', [id])
  ;({ rows: [rec] } = await db.query('select source_id, sha256 from public.source_intake_records where sha256 = $1', [sha]))
  assert.deepEqual(rec, { source_id: null, sha256: sha }) // the provenance and fingerprint stay

  await assert.rejects(asAnon(db, 'select id from public.source_intake_records'), /permission denied/)
  assert.deepEqual(await as(db, STRANGER, 'select id from public.source_intake_records'), [])
  assert.equal((await as(db, ADMIN, 'select id from public.source_intake_records')).length, 2)
  await assert.rejects(as(db, ADMIN, "update public.source_intake_records set author = 'x'"))
  await assert.rejects(as(db, ADMIN, 'delete from public.source_intake_records'))
  await db.close()
})

test('an admin upload through the API still writes its intake record', async () => {
  const { db } = await withAdmin()
  const sha = 'c'.repeat(64)
  await as(db, ADMIN, `insert into public.source_images (sha256, storage_path, mime, bytes, site, collector)
    values ($1, 'upload/cc/c.webp', 'image/webp', 10, 'upload', 'admin')`, [sha])
  const { rows } = await db.query('select collector from public.source_intake_records where sha256 = $1', [sha])
  assert.deepEqual(rows, [{ collector: 'admin' }])
  await db.close()
})

test('saved collections are admin-only, named once, and hold filter params', async () => {
  const { db } = await withAdmin()
  const params = JSON.stringify({ region: 'south_india', reaction: 'facepalm' })
  await as(db, ADMIN, "insert into public.source_collections (label, params) values ('South facepalms', $1)", [params])
  await assert.rejects(as(db, ADMIN, "insert into public.source_collections (label, params) values (' south FACEPALMS ', '{}')"))
  await assert.rejects(as(db, ADMIN, "insert into public.source_collections (label, params) values ('List', '[]')"))
  await assert.rejects(asAnon(db, 'select id from public.source_collections'), /permission denied/)
  assert.deepEqual(await as(db, STRANGER, 'select id from public.source_collections'), [])
  await assert.rejects(as(db, STRANGER, "insert into public.source_collections (label) values ('Mine')"))
  const rows = await as(db, ADMIN, 'select label, params from public.source_collections')
  assert.deepEqual(rows, [{ label: 'South facepalms', params: { region: 'south_india', reaction: 'facepalm' } }])
  await db.close()
})

test('the facet filters match exactly on analysis.metadata', async () => {
  const { db } = await withAdmin()
  await addSource(db, 'd'.repeat(64), { analysis: JSON.stringify({ description: 'romantic sunset', metadata: {
    region: 'south_india', reaction: 'facepalm', subject: ['baby', 'dog'], content_labels: ['savage'] } }) })
  const q = (where) => db.query(`select count(*)::int as n from public.source_images where ${where}`).then((r) => r.rows[0].n)
  assert.equal(await q(`analysis->'metadata'->>'region' = 'south_india'`), 1)
  assert.equal(await q(`analysis->'metadata'->'subject' @> '["dog"]'`), 1)
  assert.equal(await q(`analysis->'metadata'->'content_labels' @> '["romantic"]'`), 0) // the word in the description is not a label
  await db.close()
})
