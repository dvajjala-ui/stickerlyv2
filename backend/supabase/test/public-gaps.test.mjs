// What somebody with only the public key could still do (20261231000002): empty the catalogue with three free accounts, and
// see which admin decided about their pack.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { asAnon, project } from './project.mjs'

const ADMIN = '00000000-0000-4000-8000-0000000000ad'
const MAKER = '00000000-0000-4000-8000-00000000c001'
const ACCOUNTS = [1, 2, 3].map((i) => `00000000-0000-4000-8000-00000000e00${i}`)

async function as(db, uid, sql, params = []) {
  await db.exec('set role authenticated')
  await db.query("select set_config('request.jwt.claim.sub', $1, false)", [uid])
  try {
    return (await db.query(sql, params)).rows
  } finally {
    await db.query("select set_config('request.jwt.claim.sub', '', false)")
    await db.exec('reset role')
  }
}
const from = (db, ip) => db.query("select set_config('request.headers', $1, false)", [JSON.stringify({ 'cf-connecting-ip': ip })])

test('three free accounts on one address hide five things a day, not the whole catalogue; three people still hide anything', async () => {
  const db = await project()
  for (const id of ACCOUNTS) await db.query('insert into auth.users (id) values ($1)', [id])
  const { rows: all } = await db.query(`insert into public.stickers (recipe, kind, file_path, sha256, bytes, status)
    select 'caption', 'static', 'p/' || i || '.webp', lpad(i::text, 64, '0'), 1000, 'published' from generate_series(1, 9) i returning id`)
  const hidden = async () => (await db.query("select id from public.stickers where status = 'hidden' and hidden_reason = 'reports'")).rows.map((r) => r.id)
  await from(db, '203.0.113.1')
  for (const { id } of all.slice(0, 8)) {
    for (const who of ACCOUNTS) await as(db, who, "select public.report_content('sticker', $1, 'other', '')", [id])
  }
  assert.deepEqual((await hidden()).sort(), all.slice(0, 5).map((r) => r.id).sort(), 'the rest wait for an admin')
  for (const ip of ['198.51.100.1', '198.51.100.2', '198.51.100.3']) {
    await from(db, ip)
    await asAnon(db, "select public.report_content('sticker', $1, 'other', '')", [all[8].id])
  }
  assert.ok((await hidden()).includes(all[8].id))
  await from(db, '198.51.100.4')
  await asAnon(db, "select public.report_content('sticker', $1, 'other', '')", [all[7].id])
  await from(db, '198.51.100.5')
  await asAnon(db, "select public.report_content('sticker', $1, 'other', '')", [all[7].id])
  assert.ok((await hidden()).includes(all[7].id), 'three addresses hide what one address could not')
})

test('a creator reads the decision about their pack, never which admin made it', async () => {
  const db = await project()
  await db.query('insert into auth.users (id) values ($1), ($2)', [ADMIN, MAKER])
  await db.query("insert into public.admins (user_id, email) values ($1, 'mod@example.test')", [ADMIN])
  const { rows: [{ id }] } = await db.query(`with maker as (insert into public.creator_profiles (user_id) values ($1) returning id)
    insert into public.creator_pack_proposals (creator_id, title, kind, rating, sticker_ids)
      select id, 'Mine', 'static', 'general', array[gen_random_uuid(), gen_random_uuid(), gen_random_uuid()] from maker returning id`, [MAKER])
  await as(db, ADMIN, "select public.review_creator_pack($1, 'rejected', null, 'Too few reactions')", [id])
  await assert.rejects(as(db, MAKER, 'select reviewed_by from public.creator_pack_reviews'), /permission denied/)
  assert.deepEqual(await as(db, MAKER, 'select decision, note from public.creator_pack_reviews'), [{ decision: 'rejected', note: 'Too few reactions' }])
  // What the admin's pages ask for (creatorPacks.ts, packs.ts).
  assert.equal((await as(db, ADMIN, 'select proposal_id, decision, title, note, pack_id, reviewed_at from public.creator_pack_reviews')).length, 1)
  assert.equal((await db.query('select reviewed_by from public.creator_pack_reviews')).rows[0].reviewed_by, ADMIN, 'it is still recorded')
})
