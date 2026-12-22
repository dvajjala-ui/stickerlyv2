import assert from 'node:assert/strict'
import { test } from 'node:test'
import { randomUUID } from 'node:crypto'
import { project } from './project.mjs'

test('a creator sees what became of their own uploads, and only theirs', async t => {
  const db = await project()
  t.after(() => db.close())
  const [one, two] = [randomUUID(), randomUUID()]
  const rows = async (sql, ...args) => (await db.query(sql, args)).rows
  const as = (uid, run) => db.exec(`set request.jwt.claim.sub = '${uid}'; set role authenticated`)
    .then(run).finally(() => db.exec('reset role'))
  const mine = uid => as(uid, () => rows('select * from my_submissions()'))
  await db.exec(`insert into auth.users(id) values ('${one}'),('${two}')`)

  const ids = []
  for (const uid of [one, two]) {
    await as(uid, async () => {
      await rows('select join_creators()')
      ids.push((await rows('select reserve_sticker(null,false) as id'))[0].id)
    })
  }
  assert.deepEqual(await mine(one), [], 'a reservation without its file is not an upload')
  for (const id of ids) await rows("insert into storage.objects(bucket_id,name) values ('submissions',$1)", id + '.webp')
  const states = async uid => (await mine(uid)).map(r => [r.id, r.state])
  assert.deepEqual(await states(one), [[ids[0], 'waiting']])
  assert.deepEqual(await states(two), [[ids[1], 'waiting']])

  const [{ id: source }] = await rows(`insert into source_images(sha256,storage_path,mime,bytes,site,collector,status)
    values (repeat('a',64),'creators/a.webp','image/webp',200,'community','creator','new') returning id`)
  await rows('update sticker_submissions set source_id=$1 where id=$2', source, ids[0])
  assert.deepEqual(await states(one), [[ids[0], 'checking']])
  await rows('update sticker_submissions set rejected=true where id=$1', ids[1])
  assert.deepEqual(await states(two), [[ids[1], 'not_accepted']])

  const [{ id: sticker }] = await rows(`insert into stickers(source_id,recipe,kind,file_path,sha256,bytes,caption,status)
    values ($1,'direct','static','out.webp',repeat('e',64),200,'Chai first','published') returning id`, source)
  const [live] = await mine(one)
  assert.deepEqual([live.state, live.sticker_id, live.caption], ['published', sticker, 'Chai first'])
  for (const [status, state] of [['hidden', 'removed'], ['rejected', 'not_accepted'], ['held', 'checking']]) {
    await rows('update stickers set status=$1', status)
    const [row] = await mine(one)
    assert.deepEqual([row.state, row.sticker_id, row.caption], [state, null, null], status)
  }
  await db.exec('set role anon')
  await assert.rejects(rows('select * from my_submissions()'), /permission denied/)
  await db.exec('reset role')
})
