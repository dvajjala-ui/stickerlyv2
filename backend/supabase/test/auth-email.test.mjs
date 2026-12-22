// 20261223000004_auth_email_hook.sql with the real tools/gmail-sender/Code.gs: what the database signs, the Google
// script accepts. pg_net and Vault are stand-ins; Google's services are stubbed.
import assert from 'node:assert/strict'
import { createHmac } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import vm from 'node:vm'
import { asAnon, project } from './project.mjs'

const SECRET = 'a1'.repeat(32)
const URL = 'https://script.google.com/macros/s/AKfy_test-1/exec'
const event = (over = {}) => ({ user: { email: 'maker@example.test' },
  email_data: { token: '123456', email_action_type: 'magiclink', ...over } })

function script() {
  const sent = [], seen = new Map(), kept = new Map()
  const context = {
    Utilities: { Charset: { UTF_8: 'utf8' }, computeHmacSha256Signature: (text, key) =>
      [...createHmac('sha256', key).update(text, 'utf8').digest()].map((b) => (b > 127 ? b - 256 : b)) },
    MailApp: { sendEmail: (m) => sent.push(m), getRemainingDailyQuota: () => 100 },
    CacheService: { getScriptCache: () => ({ get: (k) => seen.get(k) ?? null, put: (k, v) => seen.set(k, v) }) },
    PropertiesService: { getScriptProperties: () => ({ getProperty: (k) => kept.get(k) ?? null, setProperty: (k, v) => kept.set(k, v) }) },
    LockService: { getScriptLock: () => ({ waitLock() {}, releaseLock() {} }) },
  }
  const source = readFileSync(new globalThis.URL('../../../tools/gmail-sender/Code.gs', import.meta.url), 'utf8')
  vm.runInNewContext(source, context)
  const now = () => Date.now() / 1000
  return { sent, handle: (body, at = now()) => ({ ...context.handle(JSON.stringify(body), at) }) }
}

async function database() {
  const db = await project()
  await db.exec(`create schema vault; create table vault.decrypted_secrets (name text, decrypted_secret text);
    create schema net; create table net.posted (id bigint generated always as identity, url text, body jsonb);
    create function net.http_post(url text, body jsonb, timeout_milliseconds int) returns bigint language sql as
      $$ insert into net.posted(url, body) values (url, body) returning id $$;`)
  const send = async (e) => (await db.query('select public.send_auth_email($1) as r', [e])).rows[0].r
  const connect = () => db.query(`insert into vault.decrypted_secrets values ('gmail_sender_url', $1), ('gmail_sender_secret', $2)`, [URL, SECRET])
  return { db, send, connect }
}

test('a sign-in code reaches Gmail once, signed, and nothing personal is kept', async () => {
  const { db, send, connect } = await database()
  assert.equal((await send(event())).error.http_code, 503, 'not set up yet')
  await connect()
  assert.deepEqual(await send(event()), {})
  const { rows: [post] } = await db.query('select url, body from net.posted')
  assert.equal(post.url, URL)
  const google = script()
  assert.throws(() => google.handle(post.body), /no key yet/)
  assert.equal(google.handle({ claim: 'short' }).error, 'key')
  assert.deepEqual(google.handle({ claim: SECRET }), { ok: true })
  assert.equal(google.handle({ claim: 'b2'.repeat(32) }).error, 'claimed', 'a key is never replaced')
  assert.deepEqual(google.handle(post.body), { ok: true })
  assert.equal(google.sent[0].to, 'maker@example.test')
  assert.match(google.sent[0].body, /123456/)
  assert.equal(google.handle(post.body).error, 'repeated')
  assert.equal(google.handle({ ...post.body, payload: post.body.payload.replace('maker', 'other') }).error, 'signature')
  assert.equal(google.handle(post.body, Date.now() / 1000 + 900).error, 'expired')
  assert.equal(google.sent.length, 1)
  const { rows } = await db.query('select * from public.auth_email_sends')
  assert.deepEqual(Object.keys(rows[0]).sort(), ['id', 'request_id', 'sent_at'])
  await db.close()
})

test('odd events, the caps and other callers send nothing', async () => {
  const { db, send, connect } = await database()
  await connect()
  assert.equal((await send(event({ email_action_type: 'email_change' }))).error.http_code, 400)
  assert.equal((await send(event({ token: '<b>1</b>' }))).error.http_code, 400)
  assert.equal((await send({})).error.http_code, 400)
  await assert.rejects(asAnon(db, 'select public.send_auth_email($1)', [event()]))
  await assert.rejects(asAnon(db, 'select * from public.auth_email_sends'))
  await db.exec('insert into public.auth_email_sends(sent_at) select now() from generate_series(1, 30)')
  assert.equal((await send(event())).error.http_code, 429, '30 an hour')
  await db.exec(`update public.auth_email_sends set sent_at = now() - interval '2 hours'`)
  assert.deepEqual(await send(event()), {})
  await db.exec(`insert into public.auth_email_sends(sent_at) select now() - interval '3 hours' from generate_series(1, 59)`)
  assert.equal((await send(event())).error.http_code, 429, '90 a day')
  assert.equal((await db.query('select count(*)::int as n from net.posted')).rows[0].n, 1)
  await db.close()
})
