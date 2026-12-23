import assert from 'node:assert/strict'
import { test } from 'node:test'
import { randomUUID } from 'node:crypto'
import { project } from './project.mjs'

const hash = n => String(n).padStart(64, '0')
const READING = { analysis: { kind: 'reaction' }, kind: 'reaction', nsfw: 'none', tags: ['wow'], frames: 1 }

async function setup(t) {
  const db = await project()
  t.after(() => db.close())
  const admin = randomUUID(), person = randomUUID(), editorial = randomUUID()
  await db.exec(`
    insert into auth.users(id) values ('${admin}'), ('${person}'), ('${editorial}');
    insert into admins(user_id,email) values ('${admin}','admin@example.test');
  `)
  const rows = async (sql, ...args) => (await db.query(sql, args)).rows
  const as = async (role, uid = '') => db.exec(`reset role; set request.jwt.claim.sub = '${uid}'; set role ${role}`)
  const files = (from, n, bytes = 900) => Array.from({ length: n }, (_, i) => ({ sha256: hash(from + i), bytes, label: `${from + i}.webp` }))
  const create = (items, { title = 'Office reactions', volume = 1, kind = 'static', rating = 'general', url = null, ai = false } = {}) =>
    rows('select * from create_owner_pack($1,$2,$3,$4,$5,$6,$7,$8)', title, volume, kind, rating, 'office', url, ai, JSON.stringify(items))
  const send = id => rows("insert into storage.objects(bucket_id,name) values ('sources',$1)", `owner/${id}.webp`)
  const claim = (n = 10) => rows('select * from claim_owner_items($1)', n)
  // What the worker does for one passed or refused file.
  const finish = async (id, reason = null, phash = 'ffffffffffffffff') => {
    if (!reason) {
      await db.exec('reset role')
      await rows("insert into storage.objects(bucket_id,name) values ('stickers',$1)", `${id}.webp`)
      await as('service_role')
    }
    const [{ r }] = await rows('select finish_owner_item($1,$2,$3,$4) as r', id, reason, JSON.stringify({ ...READING, phash }),
      reason ? null : JSON.stringify({ file_path: `${id}.webp`, caption: 'Boss aa gaya', emojis: ['😂'], quality: 7, rank: 20 }))
    return r
  }
  const list = async () => (await rows('select list_owner_packs() as l'))[0].l
  return { db, admin, person, editorial, rows, as, files, create, send, claim, finish, list }
}

test('only an admin registers packs, and only the worker decides them', async t => {
  const s = await setup(t)
  for (const [role, uid] of [['anon', ''], ['authenticated', s.person]]) {
    await s.as(role, uid)
    await assert.rejects(s.create(s.files(1, 3)), /permission denied|admin required/)
    await assert.rejects(s.list(), /permission denied|admin required/)
    await assert.rejects(s.rows('select * from check_owner_files($1)', [hash(1)]), /permission denied|admin required/)
    await assert.rejects(s.claim(), /permission denied/)
  }
  assert.deepEqual(await s.rows('select * from owner_packs'), [])
  await s.as('authenticated', s.admin)
  await assert.rejects(s.create(s.files(1, 2)), /3 to 30/)
  await assert.rejects(s.create(s.files(1, 31)), /3 to 30/)
  await assert.rejects(s.create(s.files(1, 3, 100001)), /size limit/)
  await assert.rejects(s.create(s.files(1, 3), { title: '  ' }), /check constraint/)
  await assert.rejects(s.create(s.files(1, 3), { url: 'http://plain.example' }), /check constraint/)
  const made = await s.create(s.files(1, 3))
  assert.deepEqual(made.map(r => r.item_sha256), [hash(1), hash(2), hash(3)])
  await assert.rejects(s.create(s.files(3, 3)), /already here/)
  await assert.rejects(s.rows("update owner_packs set state='public'"), /permission denied/)
  await assert.rejects(s.claim(), /permission denied/)
  await assert.rejects(s.rows("select finish_owner_item($1,'x',null,null)", made[0].item_id), /permission denied/)
  await assert.rejects(s.rows('select finish_owner_pack($1)', made[0].item_id), /permission denied/)
})

test('an upload survives a closed tab: sent files stay, the rest is found again by hash', async t => {
  const s = await setup(t)
  await s.db.exec(`insert into takedowns(sha256,reason) values ('${hash(90)}','test');
    insert into source_images(sha256,storage_path,mime,bytes,site) values ('${hash(91)}','x.webp','image/webp',9,'reddit')`)
  await s.as('authenticated', s.admin)
  const made = await s.create(s.files(1, 5))
  await s.send(made[0].item_id)
  await s.send(made[1].item_id)
  const known = await s.rows('select * from check_owner_files($1) order by sha256', [1, 3, 50, 90, 91].map(hash))
  assert.deepEqual(known.map(r => [r.sha256, r.state, r.item_id]), [[hash(1), 'sent', made[0].item_id],
    [hash(3), 'resume', made[2].item_id], [hash(90), 'taken_down', null], [hash(91), 'known', null]])
  const { waiting, packs } = await s.list()
  assert.equal(waiting, 2)
  assert.deepEqual(packs[0].items.map(i => i.sent), [true, true, false, false, false])
  await s.as('service_role')
  assert.equal((await s.claim()).length, 2) // files that never arrived are not work
  assert.deepEqual(await s.claim(), []) // leased
  assert.deepEqual(await s.rows('select * from ready_owner_packs()'), [])
  await s.as('authenticated', s.admin)
  const pack = packs[0].id
  assert.equal((await s.rows('select drop_unsent_owner_items($1) as n', pack))[0].n, 3)
  assert.deepEqual(await s.rows('select * from check_owner_files($1)', [hash(3)]), []) // may be added again
  const empty = await s.create(s.files(20, 3))
  const [{ owner_pack_id }] = await s.rows('select owner_pack_id from owner_pack_items where id=$1', empty[0].item_id)
  await s.rows('select drop_unsent_owner_items($1)', owner_pack_id)
  assert.equal((await s.list()).packs.length, 1) // a pack none of whose files arrived is gone
})

test('a pack goes public with the stickers that passed, under the editorial pseudonym', async t => {
  const s = await setup(t)
  await s.db.exec(`insert into creator_profiles(user_id,pseudonym) values ('${s.editorial}','StickerDock (editorial)')`)
  await s.as('authenticated', s.admin)
  const made = await s.create(s.files(1, 5), { volume: 2, ai: true })
  for (const m of made) await s.send(m.item_id)
  await s.as('service_role')
  const work = await s.claim(4)
  assert.deepEqual(work.map(w => w.sha256), [1, 2, 3, 4].map(hash))
  assert.deepEqual([work[0].kind, work[0].rating, work[0].category, work[0].attempts], ['static', 'general', 'office', 1])
  await assert.rejects(s.rows('select finish_owner_item($1,null,$2,null)', made[0].item_id, '{}'), /needs a reading/)
  await assert.rejects(s.rows('select finish_owner_item($1,null,$2,$3)', made[0].item_id, JSON.stringify(READING),
    JSON.stringify({ file_path: 'nowhere.webp' })), /missing sticker file/)
  assert.equal(await s.finish(made[0].item_id, 'policy:explicit_image'), 'refused')
  for (const m of made.slice(1, 4)) assert.equal(await s.finish(m.item_id), 'public')
  assert.equal(await s.finish(made[1].item_id, 'x'), 'skipped')
  const [{ id: pack }] = await s.rows('select owner_pack_id as id from owner_pack_items limit 1')
  await assert.rejects(s.rows('select finish_owner_pack($1)', pack), /still waiting/)

  // The budget ran out on the last one: its attempt is handed back and it is first in line again.
  const [last] = await s.claim()
  await s.rows('select release_owner_item($1)', last.id)
  assert.equal((await s.claim())[0].attempts, 1)
  await s.rows('select release_owner_item($1,60)', last.id)
  assert.deepEqual(await s.claim(), [])
  assert.equal(await s.finish(last.id), 'public')

  assert.deepEqual((await s.rows('select * from ready_owner_packs()')).map(r => [r.title, r.volume, r.rating]), [['Office reactions', 2, 'general']])
  assert.equal((await s.rows("select finish_owner_pack($1,'title_blocked') as p", pack))[0].p, null)
  assert.deepEqual(await s.rows('select * from ready_owner_packs()'), []) // waits for a new title
  await s.as('authenticated', s.admin)
  await s.rows("select rename_owner_pack($1,' Boss reactions ')", pack)
  await s.as('service_role')
  assert.equal((await s.rows('select * from ready_owner_packs()')).length, 1)
  const [{ p: live }] = await s.rows('select finish_owner_pack($1) as p', pack)
  assert.equal((await s.rows('select finish_owner_pack($1) as p', pack))[0].p, null) // once only

  await s.as('anon')
  assert.deepEqual((await s.rows('select title,sticker_count,rating from discover_packs')),
    [{ title: 'Boss reactions Vol 2', sticker_count: 4, rating: 'general' }])
  const shown = await s.rows('select id,ai_generated,credit from discover_pack_stickers($1)', live)
  assert.equal(shown.length, 4)
  assert.ok(shown.every(x => x.ai_generated && x.credit.author === 'StickerDock (editorial)' && !x.credit.url))
  assert.deepEqual([...new Set((await s.rows('select pseudonym from discover_creators')).map(r => r.pseudonym))], ['StickerDock (editorial)'])
  await assert.rejects(s.rows('select * from owner_packs'), /permission denied/)

  await s.as('authenticated', s.admin)
  const [shownPack] = (await s.list()).packs
  assert.deepEqual([shownPack.state, shownPack.pack_id, shownPack.items[0].reason], ['public', live, 'policy:explicit_image'])
  await assert.rejects(s.rows("select rename_owner_pack($1,'x')", pack), /finished/)
  await s.db.exec('reset role')
  assert.deepEqual(await s.rows('select status,count(*)::int n from source_images group by 1 order by 1'),
    [{ status: 'rejected', n: 1 }, { status: 'used', n: 4 }])
  const text = JSON.stringify([await s.rows('select * from owner_packs'), await s.rows('select * from packs'),
    await s.rows('select * from stickers'), await s.rows('select * from source_images')])
  assert.ok(!text.includes(s.admin) && !text.includes('admin@example.test')) // nothing says who uploaded it
})

test('takedowns are checked again when publishing, and fewer than 3 stickers make no pack', async t => {
  const s = await setup(t)
  await s.as('authenticated', s.admin)
  const made = await s.create(s.files(1, 4), { url: 'https://www.example.org/pack', rating: 'adult' })
  for (const m of made) await s.send(m.item_id)
  await s.as('service_role')
  await s.claim()
  await s.db.exec("reset role; insert into takedowns(phash,reason) values ('0000000000000001','test')")
  await s.as('service_role')
  assert.equal(await s.finish(made[0].item_id, null, '0000000000000000'), 'refused')
  for (const m of made.slice(1)) assert.equal(await s.finish(m.item_id), 'public')
  const [first] = await s.rows("select id,rating,credit from stickers where sha256=$1", hash(2))
  assert.deepEqual([first.rating, first.credit], ['adult', { site: 'example.org', url: 'https://www.example.org/pack' }])
  // One sticker taken down: the credit they share is not blocked, but the pack is now too small.
  await s.db.exec("set request.jwt.claim.role = 'service_role'")
  await s.rows("select take_down('sticker',$1,'copyright',null)", first.id)
  assert.deepEqual(await s.rows('select source_url from takedowns where source_url is not null'), [])
  const [{ id }] = await s.rows('select id from ready_owner_packs()')
  assert.equal((await s.rows('select finish_owner_pack($1) as p', id))[0].p, null)
  assert.deepEqual(await s.rows('select state,note from owner_packs'), [{ state: 'refused', note: 'too_few' }])
  assert.deepEqual(await s.rows('select * from packs'), [])
  assert.deepEqual((await s.rows('select value from settings where key=$1', 'owner_packs'))[0].value, { enabled: false, reads_per_day: 20 })
})
