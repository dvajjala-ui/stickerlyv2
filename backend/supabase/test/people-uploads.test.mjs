import assert from 'node:assert/strict'
import { test } from 'node:test'
import { randomUUID } from 'node:crypto'
import { project } from './project.mjs'

const hex = (c, n = 64) => c.repeat(n)

async function open(t) {
  const db = await project()
  t.after(() => db.close())
  const rows = async (sql, ...args) => (await db.query(sql, args)).rows
  const as = async uid => db.exec(uid === 'service'
    ? "reset role; set request.jwt.claim.sub = ''; set role service_role"
    : uid === 'owner' ? 'reset role'
      : `reset role; set request.jwt.claim.sub = '${uid || ''}'; set role ${uid ? 'authenticated' : 'anon'}`)
  const [maker, other, admin] = [randomUUID(), randomUUID(), randomUUID()]
  await db.exec(`insert into auth.users(id) values ('${maker}'), ('${other}'), ('${admin}');
    insert into admins(user_id, email) values ('${admin}', 'admin@example.org');`)
  for (const uid of [maker, other]) { await as(uid); await rows('select join_creators()') }
  const setting = async value => {
    await as('owner')
    await rows("update settings set value = value || $1::jsonb where key = 'people_uploads'", JSON.stringify(value))
  }
  const reserve = async kind => (await rows('select reserve_upload($1, null, false) as id', kind))[0].id
  const send = id => rows("insert into storage.objects(bucket_id, name) values ('submissions', $1)", id + '.webp')
  const state = async () => (await rows('select upload_state() as s'))[0].s
  /** The factory: stage the clean copy, then finish. */
  const finish = async (id, c, kind = 'picture', width = 900, height = 1200) => {
    await as('owner')
    await rows("insert into storage.objects(bucket_id, name) values ('sources', $1)", `creators/${id}/${hex(c)}.webp`)
    await as('service')
    return (await rows('select finish_people_upload($1, $2, $3, $4, $5, 4000, $6, $7) as r', kind, id, hex(c === 'a' ? 'b' : 'a'), hex(c),
      hex(c, 16), width, height))[0].r
  }
  return { db, rows, as, maker, other, admin, setting, reserve, send, state, finish }
}

test('a person sends in a picture, once, privately, and only when it is switched on and the rules are accepted', async t => {
  const { rows, as, maker, other, setting, reserve, send, state, finish } = await open(t)
  await as(maker)
  assert.deepEqual(await state(), { pictures: false, rules: 1, rules_accepted: 0, stopped: false, left_today: 5 })
  await assert.rejects(reserve('picture'), /pictures are off/)
  await assert.rejects(reserve('video'), /unknown kind of upload/)
  await setting({ pictures: true })
  await as(maker)
  await assert.rejects(reserve('picture'), /accept the upload rules/)
  await rows('select accept_upload_rules(1)')
  const id = await reserve('picture')
  await send(id)
  assert.deepEqual(await state(), { pictures: true, rules: 1, rules_accepted: 1, stopped: false, left_today: 4 })
  assert.deepEqual(await rows('select state, kind from my_submissions()'), [{ state: 'waiting', kind: 'picture' }])
  // Nobody else sees the file, the row or that it exists.
  for (const uid of [maker, other]) {
    await as(uid)
    assert.deepEqual(await rows("select name from storage.objects where bucket_id = 'submissions'"), [])
  }
  await as(other)
  assert.deepEqual(await rows('select * from my_submissions()'), [])
  await assert.rejects(rows('select * from pending_people_pictures(10)'), /permission denied/)

  await as('service')
  assert.deepEqual(await rows('select id from pending_creator_uploads(10)'), [], 'a factory that knows only stickers does not see it')
  assert.deepEqual(await rows('select id from pending_people_pictures(10)'), [{ id }])
  assert.equal((await rows("select finish_creator_upload($1, $2, $3, $4, 999) as r", id, hex('a'), hex('b'), hex('0', 16)))[0].r, 'skipped')
  assert.equal(await finish(id, 'c'), 'queued')
  assert.equal(await finish(id, 'd'), 'skipped', 'it arrives once')
  assert.deepEqual(await rows('select collector, status, width, height, bytes from source_images'),
    [{ collector: 'person-picture', status: 'new', width: 900, height: 1200, bytes: 4000 }])
})

test('stickers and pictures share the daily limit, and it can be changed', async t => {
  const { rows, as, maker, setting, reserve, state } = await open(t)
  await setting({ pictures: true, per_day: 3 })
  await as(maker)
  await rows('select accept_upload_rules(1)')
  await reserve('picture')
  await reserve('sticker')
  await rows('select reserve_sticker(null, false)')
  assert.equal((await state()).left_today, 0)
  await assert.rejects(reserve('picture'), /daily submission limit/)
  await assert.rejects(rows('select reserve_sticker(null, false)'), /daily submission limit/)
})

test('an installed app goes on sending stickers until the owner asks for the rules', async t => {
  const { rows, as, maker, setting, reserve } = await open(t)
  await as(maker)
  await rows('select reserve_sticker(null, false)')
  await setting({ rules: 2 })
  await as(maker)
  await rows('select accept_upload_rules(1)')
  await assert.rejects(rows('select reserve_sticker(null, false)'), /accept the upload rules/)
  await rows('select accept_upload_rules(2)')
  await reserve('sticker')
  await rows('select accept_upload_rules(1)')
  assert.deepEqual(await rows('select rules_version from creator_profiles'), [{ rules_version: 2 }], 'never back to an older version')
  await assert.rejects(rows('select accept_upload_rules(0)'), /unknown rules/)
  await as(null)
  await assert.rejects(rows('select accept_upload_rules(1)'), /permission denied/)
})

test('every sticker and pack says where it comes from', async t => {
  const { db, rows, as, maker, reserve, send, finish, setting } = await open(t)
  await setting({ pictures: true })
  await as(maker)
  await rows('select accept_upload_rules(1)')
  const id = await reserve('picture')
  await send(id)
  await finish(id, 'c')
  await as('owner')
  const from = async (name, collector) => (await rows(`insert into source_images(sha256, storage_path, mime, bytes, site, collector)
    values (md5($1) || md5($1), $1, 'image/webp', 400, 'x', $2) returning id`, name, collector))[0].id
  const sources = {
    person: (await rows('select source_id from sticker_submissions'))[0].source_id,
    collected: await from('web', 'handnavigate'), uploaded: await from('own', 'owner'), drawn: null,
  }
  const made = {}
  for (const [name, source] of Object.entries(sources)) {
    made[name] = []
    for (const i of [1, 2, 3]) {
      const [{ id: sticker }] = await rows(`insert into stickers(source_id, recipe, kind, file_path, sha256, bytes, status, origin)
        values ($1, 'direct', 'static', $2, md5($2) || md5($2), 400, 'published', 'ours') returning id`, source, `${name}${i}.webp`)
      made[name].push(sticker)
    }
  }
  const pack = async (title, stickers) => {
    const [{ id: p }] = await rows("insert into packs(title, kind, rating, status) values ($1, 'static', 'general', 'draft') returning id", title)
    for (const [i, s] of stickers.entries()) await rows('insert into pack_items(pack_id, sticker_id, position) values ($1, $2, $3)', p, s, i)
    await rows("update packs set status = 'published' where id = $1", p)
    return p
  }
  await pack('all ours', [...made.uploaded, ...made.drawn])
  await pack('a mix', [...made.drawn, made.collected[0]])
  const own = await pack('their own', made.person)
  await rows('update packs set creator_id = (select creator_id from sticker_submissions) where id = $1', own)
  await as(null)
  assert.deepEqual(Object.fromEntries((await rows("select split_part(file_path, '.', 1) as n, origin from discover_stickers"))
    .filter(r => r.n.endsWith('1')).map(r => [r.n, r.origin])),
  { person1: 'person', collected1: 'collected', uploaded1: 'ours', drawn1: 'ours' }, 'whatever the writer claimed')
  assert.deepEqual(Object.fromEntries((await rows('select title, origin from discover_packs')).map(r => [r.title, r.origin])),
    { 'all ours': 'ours', 'a mix': 'collected', 'their own': 'person' })
  await db.exec('reset role')
})

test('an admin stops one sender from a sticker, and what waited is not taken in', async t => {
  const { rows, as, maker, other, admin, reserve, send, finish, state } = await open(t)
  await as(maker)
  const [first, second] = [await reserve('sticker'), await reserve('sticker')]
  await send(first)
  await send(second)
  assert.equal(await finish(first, 'c', 'sticker', 512, 512), 'queued')
  await as('owner')
  const [{ id: sticker }] = await rows(`insert into stickers(source_id, recipe, kind, file_path, sha256, bytes, status)
    select source_id, 'direct', 'static', 'x.webp', repeat('e', 64), 400, 'published' from sticker_submissions where id = $1 returning id`, first)
  await as(maker)
  await assert.rejects(rows('select * from block_sender($1, true)', sticker), /admin only/)
  await as(admin)
  await assert.rejects(rows('select * from block_sender($1, true)', randomUUID()), /nobody sent this in/)
  const [blocked] = await rows("select * from block_sender($1, true, 'insults')", sticker)
  assert.match(blocked.pseudonym, /^maker_/)
  assert.equal(blocked.blocked, true)
  await as(maker)
  assert.equal((await state()).stopped, true)
  await assert.rejects(reserve('sticker'), /sending in is stopped/)
  await assert.rejects(rows('select * from creator_blocks'), /permission denied/)
  await as(other)
  await reserve('sticker')
  assert.equal(await finish(second, 'd', 'sticker', 512, 512), 'rejected')
  await as(admin)
  await rows('select * from block_sender($1, false)', sticker)
  await as(maker)
  await reserve('sticker')
})

test('a picture is not kept longer than promised', async t => {
  const { rows, as, maker, setting, reserve, send, finish } = await open(t)
  await setting({ pictures: true })
  await as(maker)
  await rows('select accept_upload_rules(1)')
  const ids = {}
  for (const name of ['waiting', 'refused', 'dull', 'public']) { ids[name] = await reserve('picture'); await send(ids[name]) }
  const sticker = await reserve('sticker')
  await send(sticker)
  await as('owner')
  await rows("insert into takedowns(phash, reason) values ($1, 'test')", hex('1', 16))
  assert.equal(await finish(ids.refused, '1'), 'rejected')
  await finish(ids.dull, 'd')
  await finish(ids.public, 'c')
  await finish(sticker, 'e', 'sticker', 512, 512)
  await as('owner')
  await rows("update source_images set status = 'rejected' where id = (select source_id from sticker_submissions where id = $1)", ids.dull)
  await rows("update source_images set status = 'used' where id = (select source_id from sticker_submissions where id = $1)", ids.public)
  await rows(`insert into stickers(source_id, recipe, kind, file_path, sha256, bytes, status)
    select source_id, 'direct', 'static', 'x.webp', repeat('9', 64), 400, 'published' from sticker_submissions where id = $1`, ids.public)
  const gone = async () => {
    await as('service')
    const found = (await rows('select bucket, name from people_pictures_to_delete(50)')).map(r => {
      const name = Object.keys(ids).find(k => r.name.includes(ids[k]))
      return `${r.bucket}:${name}`
    })
    await as('owner')
    return found.sort()
  }
  const atOnce = ['sources:refused', 'submissions:dull', 'submissions:public', 'submissions:refused']
  assert.deepEqual(await gone(), atOnce)
  await rows("update sticker_submissions set submitted_at = now() - interval '31 days'")
  assert.deepEqual(await gone(), [...atOnce, 'sources:dull'].sort())
  await rows("update stickers set status = 'hidden'")
  assert.deepEqual(await gone(), [...atOnce, 'sources:dull', 'sources:public'].sort())
  await as(maker)
  await assert.rejects(rows('select * from people_pictures_to_delete(50)'), /permission denied/)
})
