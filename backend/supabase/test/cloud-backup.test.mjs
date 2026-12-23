import assert from 'node:assert/strict'
import { test } from 'node:test'
import { randomUUID } from 'node:crypto'
import { asAnon, project } from './project.mjs'

const hash = n => n.toString(16).padStart(64, '0')

async function setup(t, phones, { on = true } = {}) {
  const db = await project()
  t.after(() => db.close())
  const rows = async (sql, ...args) => (await db.query(sql, args)).rows
  const as = async (uid, sql, ...args) => {
    await db.exec(`set request.jwt.claim.sub = '${uid}'; set role authenticated`)
    try { return (await db.query(sql, args)).rows } finally { await db.exec("reset role; set request.jwt.claim.sub = ''") }
  }
  const users = Array.from({ length: phones }, () => randomUUID())
  const accounts = []
  for (const id of users) {
    await rows('insert into auth.users(id) values ($1)', id)
    await as(id, 'select start_sync()')
    accounts.push((await as(id, 'select sync_state() as s'))[0].s.account)
  }
  const set = value => rows(`update settings set value = value || $1 where key = 'cloud_backup'`, JSON.stringify(value))
  if (on) await set({ enabled: true })
  const reserve = (uid, ...ns) => as(uid, 'select reserve_backup_files($1)',
    JSON.stringify(ns.map(n => ({ sha256: hash(n), bytes: 20000 }))))
  const put = (uid, account, n, size = 20000) => as(uid,
    "insert into storage.objects(bucket_id,name,metadata) values ('backups',$1,$2)", `${account}/${hash(n)}.webp`, JSON.stringify({ size }))
  const missing = async (uid, ...ns) => (await as(uid, 'select missing_backup_files($1) as m', ns.map(hash)))[0].m
  const save = async (uid, ...ns) => (await as(uid, 'select save_backup($1,$2) as id',
    JSON.stringify({ stickers: ns.map(n => ({ sha256: hash(n) })), packs: [] }), ns.map(hash)))[0].id
  const state = async uid => (await as(uid, 'select backup_state() as s'))[0].s
  const ago = () => rows("update cloud_backups set made_at = made_at - interval '2 minutes'")
  return { db, rows, as, users, accounts, set, reserve, put, missing, save, state, ago }
}

test('backup is off until the owner turns it on, and off stops only new backups', async t => {
  const { users: [one], accounts: [mine], set, reserve, put, save, state, as } = await setup(t, 1, { on: false })
  assert.equal((await state(one)).enabled, false)
  await assert.rejects(reserve(one, 1), /backup is off/)
  await assert.rejects(save(one), /backup is off/)
  await set({ enabled: true })
  await reserve(one, 1); await put(one, mine, 1)
  const id = await save(one, 1)
  await set({ enabled: false })
  await assert.rejects(reserve(one, 2), /backup is off/)
  assert.equal((await as(one, 'select load_backup($1) as m', id))[0].m.stickers.length, 1)
  assert.equal((await as(one, "select * from storage.objects where bucket_id='backups'")).length, 1)
  await as(one, 'select delete_backup($1)', id)
  assert.deepEqual((await state(one)).backups, [])
})

test('a cut-off backup carries on, files are kept once, and another account sees and touches nothing', async t => {
  const { db, rows, as, users: [one, two], accounts: [a1, a2], reserve, put, missing, save, state, ago } = await setup(t, 2)
  assert.deepEqual(await rows("select public, file_size_limit::int as size from storage.buckets where id='backups'"), [{ public: false, size: 500000 }])
  await assert.rejects(put(one, a1, 1), /row-level security/, 'a file must be reserved first')
  await reserve(one, 1, 2, 3)
  await put(one, a1, 1)
  await assert.rejects(save(one, 1, 2, 3), /missing files/)
  assert.deepEqual(await missing(one, 1, 2, 3), [hash(2), hash(3)])
  await reserve(one, 2, 3)
  await put(one, a1, 2); await put(one, a1, 3)
  const first = await save(one, 1, 2, 3)
  await assert.rejects(save(one, 1), /backup too soon/)
  await ago()
  assert.deepEqual(await missing(one, 1, 2, 3), [])
  await save(one, 1, 2)
  assert.equal((await rows('select * from backup_files')).length, 3)
  assert.equal((await state(one)).backups.length, 2)

  assert.equal((await as(two, 'select load_backup($1) as m', first))[0].m, null)
  await as(two, 'select delete_backup($1)', first)
  assert.equal((await state(one)).backups.length, 2)
  assert.deepEqual((await state(two)).backups, [])
  assert.deepEqual(await missing(two, 1), [hash(1)], 'having a file elsewhere is not revealed')
  await assert.rejects(save(two, 1), /missing files/)
  await reserve(one, 4)
  await assert.rejects(put(two, a1, 4), /row-level security/)
  await assert.rejects(put(two, a2, 4), /row-level security/)
  assert.deepEqual(await as(two, "select * from storage.objects where bucket_id='backups'"), [])
  await as(two, "delete from storage.objects where bucket_id='backups'")
  assert.equal((await rows("select * from storage.objects where bucket_id='backups'")).length, 3)
  for (const table of ['backup_files', 'cloud_backups']) {
    await assert.rejects(as(two, `select * from ${table}`), /permission denied/)
    await assert.rejects(asAnon(db, `select * from ${table}`), /permission denied/)
  }
  for (const call of ['backup_state()', "missing_backup_files('{}')", "reserve_backup_files('[]')", "save_backup('{}','{}')",
    'load_backup(gen_random_uuid())', 'delete_backup(gen_random_uuid())', 'spare_backup_files()', 'forget_backup_files()']) {
    await assert.rejects(asAnon(db, `select ${call}`), /permission denied/, call)
  }
})

test('the account and the project have limits that real file sizes count towards', async t => {
  const { rows, users: [one, two], accounts: [a1], set, reserve, put, as, state } = await setup(t, 2)
  await assert.rejects(reserve(one, ...Array.from({ length: 51 }, (_, i) => i)), /too many files/)
  await assert.rejects(as(one, 'select reserve_backup_files($1)', JSON.stringify([{ sha256: hash(1), bytes: 500001 }])), /check constraint/)
  await assert.rejects(as(one, 'select reserve_backup_files($1)', JSON.stringify([{ sha256: '../x', bytes: 5 }])), /check constraint/)
  await reserve(one, 1); await reserve(one, 2)
  assert.equal((await rows('select * from backup_files')).length, 1, 'an unused reservation makes room for the next')

  await put(one, a1, 2, 450000)      // promised 20 KB
  await set({ mb_per_account: 0.4 })
  await assert.rejects(reserve(one, 3), /backup quota/)
  await set({ mb_per_account: 50 })
  await reserve(one, 3)
  assert.equal((await state(one)).used, 470000)
  await set({ mb_total: 0.48 })
  await assert.rejects(reserve(two, 9), /backup space full/)
})

test('old backups and spare files go, and deleting synced data leaves nothing uncounted', async t => {
  const { rows, users: [one], accounts: [a1], reserve, put, save, state, as, ago } = await setup(t, 1)
  await reserve(one, 1, 2, 3, 4, 5)
  for (const n of [1, 2, 3, 4, 5]) await put(one, a1, n)
  for (const n of [1, 2, 3, 4]) { await save(one, n); await ago() }
  assert.equal((await state(one)).backups.length, 3)
  const spare = async all => (await as(one, 'select spare_backup_files($1) as p', all))[0].p.sort()
  assert.deepEqual(await spare(false), [], 'another phone may still be uploading')
  await rows("update backup_files set reserved_at = now() - interval '2 hours'")
  assert.deepEqual(await spare(false), [1, 5].map(n => `${a1}/${hash(n)}.webp`))
  assert.equal((await spare(true)).length, 5)
  await as(one, "delete from storage.objects where bucket_id='backups' and name = any($1)", await spare(false))
  await as(one, 'select forget_backup_files()')
  assert.equal((await rows('select * from backup_files')).length, 3)

  // One file could not be removed: it is still counted, without an owner.
  await rows("delete from storage.objects where bucket_id='backups' and name <> $1", `${a1}/${hash(4)}.webp`)
  await as(one, 'select delete_synced_data()')
  assert.deepEqual(await rows('select account_id, sha256 from backup_files'), [{ account_id: null, sha256: hash(4) }])
  assert.equal((await rows('select * from cloud_backups')).length, 0)
})
