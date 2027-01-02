import assert from 'node:assert/strict'
import { test } from 'node:test'
import { randomUUID } from 'node:crypto'
import { project } from './project.mjs'

test('only an attributed creator can propose an ordered, private pack of eligible stickers', async t => {
  const db = await project()
  t.after(() => db.close())
  const maker = randomUUID(), other = randomUUID()
  const rows = async (sql, ...args) => (await db.query(sql, args)).rows
  const login = uid => db.exec(`reset role; set request.jwt.claim.sub = '${uid}'; set role authenticated`)
  await db.exec(`
    insert into auth.users(id) values ('${maker}'), ('${other}');
    insert into creator_profiles(user_id) values ('${maker}'), ('${other}');
    insert into source_images(sha256,storage_path,mime,bytes,site,status)
      select lpad(i::text,64,'0'),i||'.webp','image/webp',400,'community','used'
        from generate_series(1,2) i;
    insert into sticker_submissions(creator_id,ai_generated,source_id)
      select c.id,false,s.id from source_images s join creator_profiles c
        on c.user_id = case s.storage_path when '1.webp' then '${maker}'::uuid else '${other}'::uuid end;
    insert into stickers(source_id,recipe,kind,rating,status,file_path,sha256,bytes)
      select src.id,'direct',case when i in (31,36,37) then 'animated' else 'static' end,
             case when i=32 then 'adult' else 'general' end,
             case when i=33 then 'hidden' else 'published' end,
             i||'.webp',lpad((100+i)::text,64,'0'),
             case when i = 35 then 100001 when i in (31,36,37) then 500000 else 100000 end
        from generate_series(1,37) i join source_images src
          on src.storage_path = case when i=34 then '2.webp' else '1.webp' end;
  `)
  const ids = (await rows("select id from stickers order by sha256")).map(r => r.id)
  const small = [ids[2],ids[0],ids[1]]
  const submit = (members, title = 'Reactions') =>
    rows('select propose_creator_pack($1,$2::uuid[]) as id', title, members)
  const read = () => rows('select id,title,kind,rating,sticker_ids from creator_pack_proposals')
  await db.exec('set role anon')
  await assert.rejects(submit(small), /permission denied/)
  await assert.rejects(read(), /permission denied/)
  await login(maker)
  await assert.rejects(submit(ids.slice(0,2)), /invalid pack size/)
  await assert.rejects(submit(ids.slice(0,31)), /invalid pack size/)
  for (const bad of [ids[0],null,randomUUID(),...ids.slice(30)]) {
    await assert.rejects(submit([ids[0],ids[1],bad]), /invalid pack members/)
  }
  await assert.rejects(submit(small, '   '), /check constraint/)
  const [{id}] = await submit(small)
  assert.deepEqual(await read(), [{id,title:'Reactions',kind:'static',rating:'general',sticker_ids:small}])
  await submit(ids.slice(0,30))
  await submit([ids[30],ids[35],ids[36]])
  await assert.rejects(rows("update creator_pack_proposals set title='new'"), /permission denied/)
  await assert.rejects(rows('insert into creator_pack_proposals default values'), /permission denied/)
  await login(other)
  assert.deepEqual(await read(), [])
  await assert.rejects(submit(small), /invalid pack members/)
  await db.exec('reset role')
  assert.deepEqual(await rows('select * from packs'), [])
  assert.deepEqual(await rows('select * from pack_items'), [])
  await db.exec("update source_images set status='taken_down'")
  await login(maker)
  await assert.rejects(submit(small), /invalid pack members/)
  // Taking a picture down also hides its stickers (20261231000003), so both are put back.
  await db.exec("reset role; update source_images set status='used'; update stickers set status='published' where hidden_reason='safety:taken_down'")
  await login(maker)
  await submit(ids.slice(4,8))
  await submit(ids.slice(10,16))
  await assert.rejects(submit(small), /daily proposal limit/)
})

test('an admin approves a proposal into a draft creator pack, or rejects it, once', async t => {
  const db = await project()
  t.after(() => db.close())
  const maker = randomUUID(), admin = randomUUID()
  const rows = async (sql, ...args) => (await db.query(sql, args)).rows
  const login = uid => db.exec(`reset role; set request.jwt.claim.sub = '${uid}'; set role authenticated`)
  await db.exec(`
    insert into auth.users(id) values ('${maker}'), ('${admin}');
    insert into admins(user_id,email) values ('${admin}','admin@example.test');
    insert into creator_profiles(user_id) values ('${maker}');
    insert into source_images(sha256,storage_path,mime,bytes,site,status)
      values (lpad('1',64,'0'),'1.webp','image/webp',400,'community','used');
    insert into sticker_submissions(creator_id,ai_generated,source_id)
      select c.id,false,s.id from source_images s, creator_profiles c;
    insert into stickers(source_id,recipe,kind,rating,status,file_path,sha256,bytes)
      select src.id,'direct','static','general','published',i||'.webp',lpad((100+i)::text,64,'0'),9000
        from generate_series(1,6) i, source_images src;
  `)
  const ids = (await rows('select id from stickers order by sha256')).map(r => r.id)
  await login(maker)
  const [{ id: first }] = await rows('select propose_creator_pack($1,$2::uuid[]) as id', 'Mere reactions', ids.slice(0, 3))
  const [{ id: second }] = await rows('select propose_creator_pack($1,$2::uuid[]) as id', 'Aur', ids.slice(3, 6))
  const review = (id, decision, title = null, note = null) =>
    rows('select review_creator_pack($1,$2,$3,$4) as pack', id, decision, title, note)

  await assert.rejects(review(first, 'approved', 'Mine'), /admin required/) // the creator cannot promote it
  await login(admin)
  assert.equal((await rows('select id from creator_pack_proposals')).length, 2) // admins see every proposal
  await assert.rejects(review(first, 'approved'), /reviewed title is required/)
  await assert.rejects(review(first, 'maybe', 'x'), /decision must be/)
  const [{ pack }] = await review(first, 'approved', '  Office reactions  ')
  await assert.rejects(review(first, 'rejected'), /already reviewed/)
  await db.exec('reset role')
  const [p] = await rows('select title,status,pack_type,rating,kind,creator_id is not null as attributed,sticker_count from packs where id=$1', pack)
  assert.deepEqual(p, { title: 'Office reactions', status: 'draft', pack_type: 'manual', rating: 'general', kind: 'static',
    attributed: true, sticker_count: 3 })
  assert.deepEqual((await rows('select sticker_id from pack_items where pack_id=$1 order by position', pack)).map(r => r.sticker_id), ids.slice(0, 3))

  // A member hidden after the proposal: approval refuses; rejection still records the decision with a note.
  await db.query("update stickers set status='hidden' where id=$1", [ids[4]])
  await login(admin)
  await assert.rejects(review(second, 'approved', 'Aur bhi'), /members changed/)
  assert.deepEqual(await review(second, 'rejected', null, 'One sticker is hidden'), [{ pack: null }])
  await login(maker)
  assert.deepEqual((await rows('select decision,note from creator_pack_reviews order by decision')).map(r => [r.decision, r.note]),
    [['approved', null], ['rejected', 'One sticker is hidden']])
  await assert.rejects(rows("insert into creator_pack_reviews(proposal_id,decision) values ($1,'rejected')", first), /permission denied/)
})
