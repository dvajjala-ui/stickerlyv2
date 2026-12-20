import assert from 'node:assert/strict'
import { test } from 'node:test'
import { randomUUID } from 'node:crypto'
import { project } from './project.mjs'

test('private creator submissions and published attribution follow ownership and moderation', async t => {
  const db = await project({
    name: '20261220000001_creator_submissions.sql',
    seed: db => db.exec('alter default privileges in schema public revoke all on tables from service_role'),
  })
  t.after(() => db.close())
  const [maker, editor, admin] = [randomUUID(), randomUUID(), randomUUID()]
  const rows = async (sql, ...args) => (await db.query(sql, args)).rows
  const login = async uid => db.exec(`
    reset role;
    set request.jwt.claim.sub = '${uid || ''}';
    set role ${uid ? 'authenticated' : 'anon'};
  `)
  const reserve = () => rows("select reserve_sticker('https://example.org/original',false) as id")
  const upload = id => rows("insert into storage.objects(bucket_id,name) values ('submissions',$1)", id + '.webp')
  const join = () => rows('select join_creators() as name')
  await db.exec(`
    insert into auth.users(id) values ('${maker}'), ('${admin}'), ('${editor}');
    insert into admins(user_id,email) values ('${admin}', 'admin@example.org');
    set role service_role;
    insert into creator_profiles(user_id,pseudonym) values ('${editor}','StickerDock (editorial)');
  `)
  await login()
  await assert.rejects(join(), /permission denied/)
  await assert.rejects(reserve(), /permission denied/)
  await assert.rejects(rows('select * from creator_profiles'), /permission denied/)
  await login(admin)
  await assert.rejects(join(), /creator account required/)
  await login(maker)
  await assert.rejects(reserve(), /creator account required/)
  const profile = await join()
  assert.match(profile[0].name, /^maker_[0-9a-f]{12}$/)
  assert.deepEqual(await join(), profile)
  await assert.rejects(rows("update creator_profiles set pseudonym='StickerDock (editorial)'"), /permission denied/)
  const [{ id }] = await reserve()
  await upload(id)
  assert.deepEqual(await rows("select * from storage.objects where bucket_id='submissions'"), [])
  await assert.rejects(rows('update sticker_submissions set source_id=gen_random_uuid()'), /permission denied/)
  for (let i = 1; i < 5; i++) await reserve()
  await assert.rejects(reserve(), /daily submission limit/)
  await login(editor)
  assert.deepEqual(await join(), [{ name: 'StickerDock (editorial)' }])
  assert.deepEqual(await rows('select * from sticker_submissions'), [])
  await assert.rejects(upload(id), /row-level security/)
  const [submission] = await reserve()
  await upload(submission.id)
  assert.deepEqual(await rows('select * from source_images'), [])

  // Simulate the trusted processor and normal worker after content checks.
  const source = randomUUID(), sticker = randomUUID()
  await db.exec(`
    reset role;
    insert into source_images(id,sha256,storage_path,mime,bytes,site)
      values ('${source}',repeat('a',64),'verified.webp','image/webp',400,'upload');
    set role service_role;
    update sticker_submissions set source_id='${source}' where id='${submission.id}';
    reset role;
    insert into stickers(id,source_id,recipe,kind,file_path,sha256,bytes)
      values ('${sticker}','${source}','upload','static','final.webp',repeat('b',64),400);
  `)
  await login()
  const bylines = () => rows('select * from discover_creators')
  assert.deepEqual(await bylines(), [])
  await db.exec("reset role; update stickers set status='published'; set role anon")
  assert.deepEqual(await bylines(), [{ sticker_id: sticker, pseudonym: 'StickerDock (editorial)' }])
  for (const uid of [maker, editor, admin]) {
    await login(uid)
    await rows("select report_content('sticker',$1,'other')", sticker)
  }
  await login()
  assert.deepEqual(await bylines(), [])
  await login(admin)
  await rows("select restore_hidden('sticker',$1)", sticker)
  assert.equal((await bylines()).length, 1)
  await rows("select take_down('sticker',$1,'copyright',null)", sticker)
  assert.deepEqual(await bylines(), [])
})
