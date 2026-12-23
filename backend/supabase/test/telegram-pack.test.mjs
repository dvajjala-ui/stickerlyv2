import assert from 'node:assert/strict'
import { test } from 'node:test'
import { callerAddress, createHandler, MAX_FILE_BYTES, publicKeys } from '../functions/telegram-pack/lib.ts'
import { asAnon, project } from './project.mjs'

// The answers are shaped after https://core.telegram.org/bots/api (StickerSet, Sticker, File), read 24 Dec 2026.
const TOKEN = '123456789:AAtestTESTtestTESTtestTESTtestTESTx'
const KEY = 'sb_publishable_test_key'
const bytes = (...head) => new Uint8Array([...head, ...new Array(40).fill(7)])
const WEBP = bytes(0x52, 0x49, 0x46, 0x46, 40, 0, 0, 0, 0x57, 0x45, 0x42, 0x50)
const WEBM = bytes(0x1a, 0x45, 0xdf, 0xa3)
const TGS = bytes(0x1f, 0x8b)

const sticker = (n, more = {}) => ({
  file_id: `SECRETFILE${n}`, file_unique_id: `uniq-${n}`, type: 'regular', width: 512, height: 480,
  is_animated: false, is_video: false, emoji: '😂', set_name: 'Cats', file_size: 50, ...more,
})
const SET = {
  name: 'Cats', title: 'Cats at work', sticker_type: 'regular',
  stickers: [sticker(1), sticker(2, { is_video: true }), sticker(3, { is_animated: true, emoji: undefined })],
}

function setup({ token = TOKEN, set = SET, allow = async () => true, override } = {}) {
  const asked = [], logged = [], clock = { now: 1_000 }
  const files = { SECRETFILE1: ['stickers/file_1.webp', WEBP], SECRETFILE2: ['stickers/file_2.webm', WEBM], SECRETFILE3: ['stickers/file_3.tgs', TGS] }
  const ok = result => Response.json({ ok: true, result })
  const telegram = async (url, init) => {
    asked.push(url)
    const special = await override?.(new URL(url), init)
    if (special) return special
    const u = new URL(url)
    if (u.pathname === `/bot${token}/getStickerSet`) {
      return u.searchParams.get('name') === 'Cats' ? ok(set)
        : Response.json({ ok: false, error_code: 400, description: 'Bad Request: STICKERSET_INVALID' }, { status: 400 })
    }
    if (u.pathname === `/bot${token}/getFile`) return ok({ file_id: 'x', file_unique_id: 'y', file_path: files[u.searchParams.get('file_id')][0] })
    const file = Object.values(files).find(([path]) => u.pathname === `/file/bot${token}/${path}`)
    return file ? new Response(file[1]) : new Response('no', { status: 404 })
  }
  const handler = createHandler({ token, keys: [KEY], allow, fetch: telegram, now: () => clock.now, log: l => logged.push(l) })
  const call = (query, { key = KEY, method = 'GET', headers = {} } = {}) =>
    handler(new Request(`https://p.supabase.co/functions/v1/telegram-pack?${query}`, { method, headers: { ...(key ? { apikey: key } : {}), ...headers } }))
  return { call, asked, logged, clock }
}
const refused = async (response, status, error) => {
  assert.equal(response.status, status)
  assert.deepEqual(await response.json(), { error })
}

test('a pack is listed with its title and kinds, and without anything that opens a file at Telegram', async () => {
  const { call } = setup()
  const response = await call('set=Cats')
  assert.equal(response.status, 200)
  assert.match(response.headers.get('cache-control'), /max-age=300/)
  const text = await response.text()
  assert.deepEqual(JSON.parse(text), {
    name: 'Cats', title: 'Cats at work', stickers: [
      { id: 'uniq-1', kind: 'still', emoji: '😂', size: 50 },
      { id: 'uniq-2', kind: 'video', emoji: '😂', size: 50 },
      { id: 'uniq-3', kind: 'tgs', emoji: '', size: 50 },
    ],
  })
  assert.ok(!text.includes('SECRETFILE') && !text.includes(TOKEN))
})

test('each kind of file comes through, and the list is asked for once', async () => {
  const { call, asked, clock } = setup()
  for (const [id, mime, body] of [['uniq-1', 'image/webp', WEBP], ['uniq-2', 'video/webm', WEBM], ['uniq-3', 'application/x-tgsticker', TGS]]) {
    const response = await call(`set=Cats&file=${id}`)
    assert.equal(response.status, 200)
    assert.equal(response.headers.get('content-type'), mime)
    assert.deepEqual(new Uint8Array(await response.arrayBuffer()), body)
    assert.ok(![...response.headers].flat().join().includes(TOKEN))
  }
  const lists = () => asked.filter(u => u.includes('getStickerSet')).length
  assert.equal(lists(), 1)
  clock.now += 6 * 60_000
  await call('set=Cats')
  assert.equal(lists(), 2, 'an old list is asked for again')
})

test('only stickers of the named set: no other file id, path or set name reaches Telegram', async () => {
  const { call, asked } = setup()
  await refused(await call('set=Cats&file=SECRETFILE1'), 404, 'not_found')
  await refused(await call('set=Cats&file=uniq-9'), 404, 'not_found')
  assert.ok(asked.every(u => !u.includes('getFile')))
  asked.length = 0
  for (const query of ['', 'set=', 'set=../getMe', 'set=a%20b', 'set=a%26name%3Db', `set=${'a'.repeat(65)}`, 'set=Cats&file=', 'set=Cats&file=../../x', 'set=Cats&file=a%2Fb']) {
    await refused(await call(query), 400, 'bad_request')
  }
  assert.deepEqual(asked, [])
})

test('needs the project key, GET, a token and room in the hour', async () => {
  const { call, asked } = setup()
  await refused(await call('set=Cats', { key: null }), 401, 'unauthorized')
  await refused(await call('set=Cats', { key: 'something else' }), 401, 'unauthorized')
  await refused(await call('set=Cats', { method: 'POST' }), 405, 'method_not_allowed')
  assert.deepEqual(asked, [])
  for (const token of ['', 'paste-the-token-here']) await refused(await setup({ token }).call('set=Cats'), 503, 'not_configured')
  const addresses = []
  const full = setup({ allow: async a => { addresses.push(a); return false } })
  await refused(await full.call('set=Cats', { headers: { 'x-forwarded-for': '1.2.3.4, 10.0.0.1' } }), 429, 'busy')
  assert.deepEqual(addresses, ['1.2.3.4'])
  assert.deepEqual(full.asked, [])
  await refused(await setup({ allow: async () => { throw new Error('counter') } }).call('set=Cats'), 500, 'server_error')
})

test("Telegram's refusals become plain codes", async () => {
  await refused(await setup().call('set=Nobody'), 404, 'not_found')
  const answering = (error_code) => setup({ override: async () => Response.json({ ok: false, error_code, description: `about ${TOKEN}` }, { status: error_code }) })
  await refused(await answering(401).call('set=Cats'), 503, 'not_configured')
  await refused(await answering(404).call('set=Cats'), 503, 'not_configured')
  await refused(await answering(429).call('set=Cats'), 429, 'busy')
  await refused(await answering(500).call('set=Cats'), 502, 'telegram_unavailable')
  await refused(await setup({ set: { ...SET, sticker_type: 'custom_emoji' } }).call('set=Cats'), 422, 'not_stickers')
})

test('a network error names the token; neither the answer nor the log does, and the next try works', async () => {
  let down = true
  const { call, logged } = setup({ override: async url => { if (down) throw new TypeError(`error sending request for url (${url})`) } })
  await refused(await call('set=Cats'), 502, 'telegram_unavailable')
  assert.ok(logged.length > 0 && logged.every(l => !l.includes('123456789') && !l.includes('AAtest')))
  down = false
  assert.equal((await call('set=Cats')).status, 200, 'a failed list is not remembered')
})

test('files that are too large, of another kind or at an odd path are refused; redirects are not followed', async () => {
  const file = answer => setup({ override: async (u, init) => { assert.equal(init.redirect, 'error'); assert.ok(init.signal); return u.pathname.startsWith('/file/') ? answer() : null } })
  const large = () => new Response(new Uint8Array(MAX_FILE_BYTES + 1))
  await refused(await file(large).call('set=Cats&file=uniq-1'), 413, 'too_large')
  await refused(await file(() => new Response(new ReadableStream({ start(c) { c.enqueue(new Uint8Array(MAX_FILE_BYTES)); c.enqueue(WEBP); c.close() } }))).call('set=Cats&file=uniq-1'), 413, 'too_large')
  await refused(await file(() => new Response('<html>')).call('set=Cats&file=uniq-1'), 502, 'telegram_unavailable')
  await refused(await file(() => new Response(WEBP, { status: 404 })).call('set=Cats&file=uniq-1'), 502, 'telegram_unavailable')
  const big = setup({ set: { ...SET, stickers: [sticker(1, { file_size: MAX_FILE_BYTES + 1 })] } })
  await refused(await big.call('set=Cats&file=uniq-1'), 413, 'too_large')
  assert.ok(big.asked.every(u => !u.includes('getFile')))
  const odd = setup({ override: async u => u.pathname.endsWith('/getFile') ? Response.json({ ok: true, result: { file_path: '../../bot1/getMe' } }) : null })
  await refused(await odd.call('set=Cats&file=uniq-1'), 502, 'telegram_unavailable')
  assert.ok(odd.asked.every(u => !u.includes('/file/')))
})

test('the project keys and the caller address are read as Supabase gives them', () => {
  assert.deepEqual(publicKeys('{"default":"sb_publishable_abcdefgh"}', 'eyJhbGciOiJIUzI1NiJ9'), ['sb_publishable_abcdefgh', 'eyJhbGciOiJIUzI1NiJ9'])
  assert.deepEqual(publicKeys(undefined, ''), [])
  assert.deepEqual(publicKeys('not json', undefined), [])
  assert.equal(callerAddress(new Headers({ 'cf-connecting-ip': '9.9.9.9', 'x-forwarded-for': '1.1.1.1' })), '9.9.9.9')
  assert.equal(callerAddress(new Headers()), '')
})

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
