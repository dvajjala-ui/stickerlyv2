// take_telegram_request(): the hourly limit behind the Telegram import, and who may call it.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { asAnon, project } from './project.mjs'

test('the hourly count: per address and for everybody, no address kept, and not callable with the app key', async t => {
  const db = await project()
  t.after(() => db.close())
  const take = async a => (await db.query('select take_telegram_request($1) as ok', [a])).rows[0].ok
  assert.equal(await take('1.2.3.4'), true)
  await db.query("update telegram_requests set n = 1499 where who <> 'all'")
  assert.equal(await take('1.2.3.4'), true, 'the 1500th')
  assert.equal(await take('1.2.3.4'), false)
  assert.equal(await take('5.6.7.8'), true, 'another address has its own hour')
  assert.equal((await db.query("select n from telegram_requests where who = 'all'")).rows[0].n, 3, 'a refused request is not counted for all')
  assert.ok((await db.query('select who from telegram_requests')).rows.every(r => r.who === 'all' || /^[0-9a-f]{64}$/.test(r.who)))
  await db.query("update telegram_requests set n = 15000 where who = 'all'")
  assert.equal(await take('5.6.7.8'), false)
  await db.query("update telegram_requests set hour = hour - interval '2 days'")
  await take('7.7.7.7')
  assert.equal((await db.query('select count(*)::int as n from telegram_requests')).rows[0].n, 2, 'old rows go')
  await assert.rejects(asAnon(db, "select take_telegram_request('1.2.3.4')"), /permission denied/)
  await assert.rejects(asAnon(db, 'select * from telegram_requests'), /permission denied/)
})
