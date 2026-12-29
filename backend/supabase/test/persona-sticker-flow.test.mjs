import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { test } from 'node:test'
import { project } from './project.mjs'

test('guest, email account, visitor and admin stay separate across uploads and sticker reports', async t => {
  const db = await project()
  t.after(() => db.close())
  const rows = async (sql, params = []) => (await db.query(sql, params)).rows
  const guest = randomUUID()
  const emailUser = randomUUID()
  const admin = randomUUID()
  await rows('insert into auth.users (id, email) values ($1, null), ($2, $3), ($4, $5)',
    [guest, emailUser, 'creator@example.test', admin, 'moderator@example.test'])
  await rows('insert into public.admins (user_id, email) values ($1, $2)', [admin, 'moderator@example.test'])

  async function as(uid, sql, params = []) {
    await rows("select set_config('request.jwt.claim.sub', $1, false), set_config('request.headers', $2, false)",
      [uid ?? '', uid ? '{}' : JSON.stringify({ 'x-forwarded-for': '192.0.2.10' })])
    await db.exec(uid ? 'set role authenticated' : 'set role anon')
    try {
      return await rows(sql, params)
    } finally {
      await db.exec('reset role')
    }
  }

  const join = uid => as(uid, 'select public.join_creators() as name')
  const reserve = uid => as(uid, 'select public.reserve_sticker(null, false) as id')
  const upload = (uid, id) => as(uid, "insert into storage.objects(bucket_id, name) values ('submissions', $1)", [id + '.webp'])
  const mine = uid => as(uid, 'select id, state from public.my_submissions()')

  await assert.rejects(reserve(null), /permission denied/)
  const [guestProfile] = await join(guest)
  const [emailProfile] = await join(emailUser)
  assert.notEqual(guestProfile.name, emailProfile.name)
  assert.deepEqual(await join(guest), [guestProfile])
  const [{ id: guestUpload }] = await reserve(guest)
  const [{ id: emailUpload }] = await reserve(emailUser)
  await assert.rejects(upload(emailUser, guestUpload), /row-level security/)
  await upload(guest, guestUpload)
  await upload(emailUser, emailUpload)
  assert.deepEqual(await mine(guest), [{ id: guestUpload, state: 'waiting' }])
  assert.deepEqual(await mine(emailUser), [{ id: emailUpload, state: 'waiting' }])

  const cases = [
    ['baby', 'static', 'general', 'published'],
    ['reactions', 'animated', 'general', 'published'],
    ['couples', 'static', 'adult', 'published'],
    ['funny', 'static', 'general', 'rejected'],
  ]
  const ids = []
  for (const [index, item] of cases.entries()) {
    const [{ id }] = await rows(`insert into public.stickers
      (recipe, category, kind, rating, status, caption, bytes, file_path, sha256)
      values ('direct', $1, $2, $3, $4, 'Reaction test', 1000, $5, $6) returning id`,
    [...item, 'persona-test/' + index + '.webp', String(index + 1).padStart(64, '0')])
    ids.push(id)
  }
  const search = async (uid, adults = false) =>
    (await as(uid, "select id from public.search_stickers_v2('reaction', $1)", [adults])).map(({ id }) => id).sort()
  for (const uid of [null, guest, emailUser]) {
    assert.deepEqual(await search(uid), ids.slice(0, 2).sort())
    assert.deepEqual(await search(uid, true), ids.slice(0, 3).sort())
  }

  const report = uid => as(uid, "select public.report_content('sticker', $1, 'other', '')", [ids[1]])
  const restore = uid => as(uid, "select public.restore_hidden('sticker', $1) as restored", [ids[1]])
  await report(guest)
  await report(guest)
  await report(emailUser)
  assert.ok((await search(null)).includes(ids[1]), 'repeats from the same guest count once')
  await report(null)
  assert.deepEqual(await search(guest), [ids[0]], 'three distinct reports hide only their target')
  await assert.rejects(restore(guest), /not allowed/)
  assert.deepEqual(await restore(admin), [{ restored: true }])
  assert.deepEqual(await search(null), ids.slice(0, 2).sort())
})
