import assert from 'node:assert/strict'
import { test } from 'node:test'
import { randomUUID } from 'node:crypto'
import { asAnon, project } from './project.mjs'

const HOUR = 3_600_000

async function setup(t, phones) {
  const db = await project()
  t.after(() => db.close())
  const rows = async (sql, ...args) => (await db.query(sql, args)).rows
  const as = async (uid, sql, ...args) => {
    await db.exec(`set request.jwt.claim.sub = '${uid}'; set role authenticated`)
    try { return (await db.query(sql, args)).rows } finally { await db.exec("reset role; set request.jwt.claim.sub = ''") }
  }
  const users = Array.from({ length: phones }, () => randomUUID())
  for (const id of users) await rows('insert into auth.users(id) values ($1)', id)
  const sticker = async (n, status = 'published') => (await rows(
    `insert into stickers(recipe,kind,file_path,sha256,bytes,status) values ('direct','static',$1,$2,200,$3) returning id`,
    `${n}.webp`, n.toString(16).padStart(64, '0'), status))[0].id
  const like = (uid, id, liked, age = 0, first = false) =>
    as(uid, 'select set_sticker_likes($1, $2)', JSON.stringify([{ id, liked, age }]), first)
  const mine = async uid => {
    const [{ my_likes: m }] = await as(uid, 'select my_likes()')
    return { liked: m.liked.map(l => l.id).sort(), unliked: m.unliked.map(l => l.id).sort() }
  }
  const code = async uid => (await as(uid, 'select renew_sync_code() as r'))[0].r.code
  const join = async (uid, c) => (await as(uid, 'select join_sync($1) as r', c))[0].r
  const on = async uid => (await as(uid, 'select sync_state() as s'))[0].s
  return { db, rows, as, users, sticker, like, mine, code, join, on }
}

test('one like per account, totals for everyone, and nobody can read who liked what', async t => {
  const { db, rows, as, users: [one, two], sticker, like, mine } = await setup(t, 2)
  const [a, b, draft] = [await sticker(1), await sticker(2), await sticker(3, 'draft')]
  await assert.rejects(like(one, a, true), /sync is off/)
  for (const uid of [one, two]) { await as(uid, 'select start_sync()'); await as(uid, 'select start_sync()') }
  assert.equal((await rows('select * from sync_accounts')).length, 2, 'starting twice makes one account')

  await like(one, a, true); await like(one, a, true); await like(one, b, true); await like(two, a, true)
  await like(one, draft, true)
  await like(one, randomUUID(), true)
  assert.deepEqual(await mine(one), { liked: [a, b].sort(), unliked: [] })
  assert.deepEqual(await mine(two), { liked: [a], unliked: [] })
  const counts = async () => Object.fromEntries((await asAnon(db, 'select * from sticker_like_counts($1)', [[a, b, draft]]))
    .map(r => [r.sticker_id, r.likes]))
  assert.deepEqual(await counts(), { [a]: 2, [b]: 1 })
  await like(one, a, false)
  assert.deepEqual(await counts(), { [a]: 1, [b]: 1 })

  for (const table of ['sticker_likes', 'sticker_unlikes', 'sync_accounts', 'sync_phones', 'sync_tries']) {
    await assert.rejects(asAnon(db, `select * from ${table}`), /permission denied/, table)
    await assert.rejects(as(two, `select * from ${table}`), /permission denied/, table)
    await assert.rejects(as(two, `delete from ${table}`), /permission denied/, table)
    await db.exec('set role service_role')
    await assert.rejects(rows(`select * from ${table}`), /permission denied/, table)
    await db.exec('reset role')
  }
  await assert.rejects(as(two, 'insert into sticker_likes(sticker_id,account_id) values ($1,$2)', a, randomUUID()), /permission denied/)
  await assert.rejects(as(two, 'select sync_account()'), /permission denied/)
  for (const call of ['my_likes()', 'sync_state()', 'start_sync()', 'renew_sync_code()', "join_sync('x')", "set_sticker_likes('[]')"]) {
    await assert.rejects(asAnon(db, `select ${call}`), /permission denied/, call)
  }

  // Gone with the sticker, hidden with a hidden one, and gone with the account.
  await rows("update stickers set status='hidden' where id=$1", a)
  assert.deepEqual(await counts(), { [b]: 1 })
  await rows("update stickers set status='taken_down' where id=$1", a)
  assert.equal((await rows('select * from sticker_likes where sticker_id=$1', a)).length, 0)
  await rows('delete from auth.users where id=$1', one)
  assert.equal((await rows('select * from sticker_likes')).length, 0)
  assert.equal((await rows('select * from sync_accounts')).length, 1)
})

test('the last change wins whichever phone sends first, and a first merge loses no like', async t => {
  const { as, users: [one, two, three], sticker, like, mine, code, join, on } = await setup(t, 3)
  const [a, b, c] = [await sticker(1), await sticker(2), await sticker(3)]
  await as(one, 'select start_sync()')
  assert.equal(await join(two, await code(one)), 'joined')
  assert.equal((await on(two)).phones, 2)

  await like(two, a, true, 1 * HOUR)
  await like(one, a, false, 5 * HOUR)          // older than the like: ignored
  assert.deepEqual((await mine(one)).liked, [a])
  await like(one, a, false, 0)
  await like(two, a, true, 2 * HOUR)           // older than the unlike: ignored
  assert.deepEqual(await mine(two), { liked: [], unliked: [a] })
  await like(two, a, true, -9 * HOUR)          // a clock in the future counts as now
  assert.deepEqual((await mine(one)).liked, [a])

  // Liked long ago on a phone that joins now, unliked in the account since: the like stays.
  await like(one, a, false, 0)
  await like(one, b, true, 0)
  assert.equal(await join(three, await code(one)), 'joined')
  await like(three, a, true, 900 * HOUR, true)
  await like(three, c, true, 900 * HOUR, true)
  assert.deepEqual(await mine(one), { liked: [a, b, c].sort(), unliked: [] })
})

test('likes have a size and a daily limit', async t => {
  const { rows, as, users: [one], sticker, like } = await setup(t, 1)
  const a = await sticker(1)
  await as(one, 'select start_sync()')
  const many = JSON.stringify(Array(201).fill({ id: a, liked: true, age: 0 }))
  await assert.rejects(as(one, 'select set_sticker_likes($1)', many), /bad likes/)
  await assert.rejects(as(one, 'select set_sticker_likes($1)', '{}'), /bad likes/)
  await rows('update sync_accounts set like_changes = 5000')
  await assert.rejects(like(one, a, true), /daily like limit/)
  await rows('update sync_accounts set like_day = current_date - 1')
  await like(one, a, true)
  assert.equal((await rows('select like_changes from sync_accounts'))[0].like_changes, 1)
})

test('the sync code is strong, stored as a hash, renewable, stoppable and limited', async t => {
  const { rows, as, users, code, join, on } = await setup(t, 13)
  const [one, two, guesser] = users
  await assert.rejects(as(one, 'select renew_sync_code()'), /sync is off/)
  await as(one, 'select start_sync()')
  const first = await code(one)
  assert.match(first, /^[0-9A-HJKMNP-TV-Z]{25}$/)       // 32 choices each: 125 bits
  const stored = JSON.stringify(await rows('select * from sync_accounts'))
  assert.ok(!stored.includes(first), 'only a hash is stored')

  const second = await code(one)
  assert.notEqual(second, first)
  assert.equal(await join(two, first), 'wrong', 'a renewed code stops the old one')
  assert.equal(await join(two, second), 'joined')
  assert.equal(await join(two, second), 'joined', 'asking again after a lost answer is fine')
  await as(guesser, 'select start_sync()')
  assert.equal(await join(guesser, second), 'already')
  await as(two, 'select stop_sync_code()')              // any phone of the account may
  assert.equal(await join(users[3], second), 'wrong')
  assert.equal((await on(one)).code_made_at, null)

  const third = await code(one)
  for (let i = 0; i < 9; i++) assert.equal(await join(guesser, null), 'wrong')
  assert.equal(await join(guesser, third), 'wait')
  await rows("update sync_tries set since = now() - interval '61 minutes'")
  assert.equal(await join(guesser, third), 'already')

  for (const uid of users.slice(3, 11)) assert.equal(await join(uid, third), 'joined')
  assert.equal(await join(users[11], third), 'full')
  assert.equal((await on(users[11])).on, false)
})

test('leaving keeps the other phones, and deleting removes everything', async t => {
  const { rows, as, users: [one, two, other], sticker, like, mine, code, join, on } = await setup(t, 3)
  const a = await sticker(1)
  await as(one, 'select start_sync()')
  await as(other, 'select start_sync()')
  await join(two, await code(one))
  await like(one, a, true); await like(other, a, true)
  await as(one, 'select leave_sync()')
  assert.deepEqual([(await on(one)).on, (await on(two)).on], [false, true])
  assert.deepEqual((await mine(two)).liked, [a])
  await as(two, 'select leave_sync()')
  assert.equal((await rows('select * from sync_accounts')).length, 1, 'the account goes with its last phone')
  await as(other, 'select delete_synced_data()')
  assert.equal((await on(other)).on, false)
  assert.equal((await rows('select * from sticker_likes')).length + (await rows('select * from sync_phones')).length, 0)
})
