import assert from 'node:assert/strict'
import { test } from 'node:test'
import { randomUUID } from 'node:crypto'
import { asAnon, project } from './project.mjs'

test('an admin removes a sticker from one public pack and records the change for followers', async t => {
  const db = await project()
  t.after(() => db.close())
  const admin = randomUUID(), creator = randomUUID()
  const rows = async (sql, ...args) => (await db.query(sql, args)).rows
  const login = uid => db.exec("reset role; set request.jwt.claim.sub = '" + uid + "'; set role authenticated")
  await rows('insert into auth.users(id) values ($1), ($2)', admin, creator)
  await rows('insert into admins(user_id, email) values ($1, $2)', admin, 'moderator@example.test')
  const stickers = (await rows(`
    insert into stickers (recipe,kind,rating,status,file_path,sha256,bytes)
    select 'direct','static','general','published',i||'.webp',lpad(i::text,64,'0'),2000
    from generate_series(1,5) i returning id`)).map(row => row.id)
  const makePack = async (title, members) => {
    const [{ id }] = await rows(`
      insert into packs (title,kind,rating,status,published_at,cover_sticker_id)
      values ($1,'static','general','published',now(),$2) returning id`, title, members[0])
    await rows(`
      insert into pack_items (pack_id,sticker_id,position)
      select $1,id,ord-1 from unnest($2::uuid[]) with ordinality as m(id,ord)`, id, members)
    return id
  }
  const pack = await makePack('Reaction Pack', stickers.slice(0, 4))
  const other = await makePack('Sunday Pack', [stickers[0], stickers[3], stickers[4]])
  const [before] = await rows('select version from packs where id=$1', pack)
  const removeSql = 'select remove_public_pack_sticker($1,$2) as result'
  const removedSql = 'select * from discover_pack_removals($1)'

  await assert.rejects(asAnon(db, removeSql, [pack, stickers[0]]), /permission denied/)
  await login(creator)
  await assert.rejects(rows(removeSql, pack, stickers[0]), /admin required/)
  await assert.rejects(rows('select * from pack_item_removals'), /permission denied/)
  await login(admin)
  assert.deepEqual(await rows(removeSql, pack, stickers[0]), [{ result: 'removed' }])
  assert.deepEqual(await rows(removeSql, pack, stickers[0]), [{ result: 'already_removed' }])
  await db.exec('reset role')

  assert.deepEqual(await rows('select version,sticker_count,cover_sticker_id,status from packs where id=$1', pack),
    [{ version: before.version + 1, sticker_count: 3, cover_sticker_id: stickers[1], status: 'published' }])
  assert.deepEqual((await asAnon(db, 'select id from discover_pack_stickers($1)', [pack])).map(r => r.id), stickers.slice(1, 4))
  assert.deepEqual((await asAnon(db, 'select id from discover_pack_stickers($1)', [other])).map(r => r.id),
    [stickers[0], stickers[3], stickers[4]])
  assert.deepEqual(await asAnon(db, removedSql, [pack]), [{ sticker_id: stickers[0], sha256: '1'.padStart(64, '0') }])
  assert.deepEqual(await asAnon(db, removedSql, [other]), [])
  await db.exec('reset request.jwt.claim.sub; set role service_role')
  assert.deepEqual(await rows('select pack_id, sticker_id from pack_item_removals'), [{ pack_id: pack, sticker_id: stickers[0] }])
  // A stale factory run cannot put the removed member back in the same pack.
  assert.deepEqual(await rows('insert into pack_items (pack_id,sticker_id,position) values ($1,$2,0) returning sticker_id',
    pack, stickers[0]), [])
  await login(admin)
  assert.deepEqual(await rows(removeSql, pack, stickers[1]), [{ result: 'unpublished' }])
  await db.exec('reset role')
  await rows("update packs set cover_sticker_id=$1, status='published', version=$2 where id=$3",
    stickers[0], before.version, pack)
  assert.deepEqual(await rows('select version,sticker_count,cover_sticker_id,status from packs where id=$1', pack),
    [{ version: before.version + 2, sticker_count: 2, cover_sticker_id: stickers[2], status: 'draft' }])
  assert.deepEqual(await asAnon(db, 'select id from discover_pack_stickers($1)', [pack]), [])
  assert.deepEqual(new Set((await asAnon(db, removedSql, [pack])).map(r => r.sticker_id)), new Set(stickers.slice(0, 2)))

  await rows("update packs set status='hidden' where id=$1", other)
  await login(admin)
  assert.deepEqual(await rows(removeSql, other, stickers[0]), [{ result: 'removed' }])
  await db.exec('reset role')
  assert.deepEqual(await rows('select status from packs where id=$1', other), [{ status: 'hidden' }])
  assert.deepEqual(await asAnon(db, removedSql, [other]), [{ sticker_id: stickers[0], sha256: '1'.padStart(64, '0') }])
  await rows('delete from packs where id=$1', other)
  assert.equal((await asAnon(db, removedSql, [other])).length, 1, 'offline followers still get the explicit removal')
})
