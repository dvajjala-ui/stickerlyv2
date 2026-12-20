import assert from 'node:assert/strict'
import { test } from 'node:test'
import { randomUUID } from 'node:crypto'
import { project } from './project.mjs'

test('creator intake is service-only, idempotent and respects provenance and takedowns', async t => {
  const db = await project()
  t.after(() => db.close())
  const uid = randomUUID()

  const rows = async (sql, ...args) => (await db.query(sql, args)).rows
  const pending = () => rows('select * from pending_creator_uploads(10)')
  const finish = (id, hash = 'a') => rows(
    "select finish_creator_upload($1,repeat('d',64),repeat($2,64),repeat('0',16),999) as result", id, hash)
  await db.exec(`
    insert into auth.users(id) values ('${uid}');
    insert into creator_profiles(user_id,pseudonym) values ('${uid}','StickerDock (editorial)');
    set request.jwt.claim.sub = '${uid}';
    set role authenticated;
  `)
  const reservations = []
  for (let i = 0; i < 4; i++) {
    const [{id}] = await rows('select reserve_sticker(null,true) as id')
    reservations.push(id)
    if (i < 3) await rows("insert into storage.objects(bucket_id,name) values ('submissions',$1)", id+'.webp')
  }
  const [one, two, three] = reservations
  await assert.rejects(pending(), /permission denied/)
  await assert.rejects(finish(one), /permission denied/)
  await db.exec('reset role; set role service_role')
  assert.equal((await pending()).length, 3)
  await assert.rejects(finish(one), /missing private upload/)
  await db.exec('reset role')
  for (const [id, hash] of [[one,'a'],[two,'a'],[three,'c']]) {
    await rows("insert into storage.objects(bucket_id,name) values ('sources',$1)", 'creators/'+id+'/'+hash.repeat(64)+'.webp')
  }
  await db.exec('set role service_role')
  assert.deepEqual(await finish(one), [{result:'queued'}])
  assert.deepEqual(await finish(one), [{result:'skipped'}])
  assert.deepEqual(await finish(two), [{result:'rejected'}])
  await db.exec("insert into takedowns(phash,reason) values ('0000000000000001','test')")
  assert.deepEqual(await finish(three,'c'), [{result:'rejected'}])
  assert.deepEqual(await pending(), [])
  assert.deepEqual(await rows('select status,author from source_images'), [{status:'new',author:'StickerDock (editorial)'}])
  assert.deepEqual(await rows('select * from stickers'), [])
  const [{id: sticker,ai_generated}] = await rows(`
    insert into stickers(source_id,recipe,kind,file_path,sha256,bytes,ai_generated,status)
      select id,'direct','static','out.webp',repeat('e',64),200,false,'published' from source_images
      returning id,ai_generated`)
  assert.equal(ai_generated,true)
  await db.exec("set request.jwt.claim.role = 'service_role'")
  await rows("select take_down('sticker',$1,'copyright',null)",sticker)
  await assert.rejects(rows("update stickers set status='published'"), /creator source taken down/)
})
