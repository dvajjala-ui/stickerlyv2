// 20261223000003_sticker_grades.sql: admin-only good/bad grades, kept apart from the sticker row.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { asAnon, project } from './project.mjs'

const ADMIN = '00000000-0000-4000-8000-0000000000b1'
const STRANGER = '00000000-0000-4000-8000-0000000000b2'

test('only admins grade; a grade never changes the sticker and goes with it', async () => {
  const db = await project()
  await db.query("insert into auth.users (id, email) values ($1, 'a@example.test'), ($2, 's@example.test')", [ADMIN, STRANGER])
  await db.query("insert into public.admins (user_id, email) values ($1, 'a@example.test')", [ADMIN])
  const { rows: [{ id }] } = await db.query(`insert into public.stickers (recipe, kind, file_path, sha256, bytes, status, caption)
    values ('caption', 'static', 'g/1.webp', $1, 1000, 'published', 'Chai time') returning id, updated_at`, ['e'.repeat(64)])
  const before = (await db.query('select updated_at from public.stickers where id = $1', [id])).rows[0]
  const as = async (uid, sql, params = []) => {
    await db.exec(`reset role; set request.jwt.claim.sub = '${uid}'; set role authenticated`)
    try { return (await db.query(sql, params)).rows } finally { await db.exec('reset role') }
  }
  await assert.rejects(as(STRANGER, "insert into public.sticker_grades (sticker_id, grade) values ($1, 'good')", [id]))
  await assert.rejects(asAnon(db, 'select * from public.sticker_grades'))
  await as(ADMIN, "insert into public.sticker_grades (sticker_id, grade) values ($1, 'good')", [id])
  await as(ADMIN, "insert into public.sticker_grades (sticker_id, grade, note) values ($1, 'bad', 'words too small') on conflict (sticker_id) do update set grade = excluded.grade, note = excluded.note", [id])
  await assert.rejects(as(ADMIN, "update public.sticker_grades set grade = 'meh'"))
  const [g] = await as(ADMIN, 'select grade, note, graded_by from public.sticker_grades')
  assert.deepEqual(g, { grade: 'bad', note: 'words too small', graded_by: ADMIN })
  assert.deepEqual(await as(STRANGER, 'select * from public.sticker_grades'), [])
  assert.deepEqual((await db.query('select updated_at from public.stickers where id = $1', [id])).rows[0], before)
  await db.query('delete from public.stickers where id = $1', [id])
  assert.equal((await db.query('select count(*)::int as n from public.sticker_grades')).rows[0].n, 0)
  await db.close()
})
