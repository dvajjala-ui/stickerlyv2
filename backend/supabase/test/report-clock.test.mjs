// The report clock (20261230000001): a number for every report, 24 hours for an admin, then the item goes down by itself;
// the daily limit; the admin's answers; one sticker out everywhere; and the mails with the real Code.gs.
import assert from 'node:assert/strict'
import { createHmac } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { after, before, beforeEach, describe, test } from 'node:test'
import vm from 'node:vm'
import { asAnon, project } from './project.mjs'

const ADMIN = '00000000-0000-4000-8000-0000000000ad'
const PHONE = '00000000-0000-4000-8000-0000000000f1'
const TICKET = /^SD-[A-HJKMNP-Z2-9]{5}$/

describe('reports with a number and a clock', () => {
  let db
  let n = 0
  const rows = async (sql, params = []) => (await db.query(sql, params)).rows
  const one = async (sql, params = []) => (await rows(sql, params))[0]
  const from = (ip) => db.query("select set_config('request.headers', $1, false)", [ip ? JSON.stringify({ 'cf-connecting-ip': ip }) : ''])
  async function as(uid, sql, params = []) {
    await db.exec('set role authenticated')
    await db.query("select set_config('request.jwt.claim.sub', $1, false)", [uid])
    try {
      return (await db.query(sql, params)).rows
    } finally {
      await db.query("select set_config('request.jwt.claim.sub', '', false)")
      await db.exec('reset role')
    }
  }
  async function sticker(extra = {}) {
    n += 1
    const row = { recipe: 'caption', kind: 'static', rating: 'general', category: 'funny', caption: `Chai ${n}`, file_path: `c/${n}.webp`,
      sha256: n.toString(16).padStart(64, '0'), bytes: 1000, status: 'published', ...extra }
    const c = Object.keys(row)
    return (await one(`insert into public.stickers (${c.join(', ')}) values (${c.map((_, i) => `$${i + 1}`).join(', ')}) returning id`, Object.values(row))).id
  }
  async function pack(size) {
    const { id } = await one(`insert into public.packs (title, kind, status) values ('Chai Time', 'static', 'published') returning id`)
    const inside = []
    for (let i = 0; i < size; i++) {
      inside.push(await sticker())
      await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [id, inside[i], i])
    }
    return { id, inside }
  }
  async function report(id, { ip = '203.0.113.1', type = 'sticker', reason = 'other', mail = null } = {}) {
    await from(ip)
    return (await asAnon(db, 'select * from public.submit_report($1, $2, $3, $4, $5)', [type, id, reason, 'why', mail]))[0]
  }
  const later = (hours) => db.query('update public.reports set due_at = due_at - make_interval(hours => $1), created_at = created_at - make_interval(hours => $1)', [hours])
  const clock = async () => (await one('select public.run_report_clock() as n')).n
  const state = async (id, table = 'stickers') => one(`select status, hidden_reason from public.${table} where id = $1`, [id])
  const idOf = async (ticket) => (await one('select id from public.reports where ticket = $1', [ticket])).id
  const answer = async (ticket, action, message = '', which = null) =>
    (await as(ADMIN, 'select public.answer_report($1, $2, $3, $4) as mails', [await idOf(ticket), action, message, which]))[0].mails
  const up = { status: 'published', hidden_reason: null }

  before(async () => {
    db = await project()
    await db.query("insert into auth.users (id, email) values ($1, 'mod@example.test'), ($2, null)", [ADMIN, PHONE])
    await db.query("insert into public.admins (user_id, email) values ($1, 'mod@example.test')", [ADMIN])
  })
  after(() => db.close())
  beforeEach(async () => {
    await db.exec('truncate public.reports, public.stickers, public.packs, public.takedowns cascade; delete from storage.objects; delete from public.auth_email_sends')
    await db.query(`update public.settings set value = '{"on": true, "hours": 24, "per_person": 5, "urgent": true, "mail": false}' where key = 'report_clock'`)
  })

  test('a report gets a number and a time; the same person asking again gets the same number', async () => {
    const id = await sticker()
    const first = await report(id)
    assert.match(first.ticket, TICKET)
    assert.ok(Math.abs(first.due_at - Date.now() - 24 * 3600e3) < 60e3)
    assert.equal((await report(id)).ticket, first.ticket)
    assert.notEqual((await report(id, { ip: '203.0.113.2' })).ticket, first.ticket)
    assert.deepEqual((await asAnon(db, 'select state from public.report_status($1)', [` ${first.ticket.toLowerCase()} `])), [{ state: 'open' }])
    assert.deepEqual(await asAnon(db, "select * from public.report_status('SD-22222')"), [])
    await assert.rejects(report('00000000-0000-4000-8000-000000000999'), /nothing to report/)
    await assert.rejects(report(id, { ip: '203.0.113.3', mail: 'not an address' }), /check/)
    await assert.rejects(asAnon(db, 'select contact_email from public.reports'), /permission denied/)
    assert.deepEqual(await as(PHONE, 'select contact_email from public.reports'), [])
  })

  test('the old way to report keeps nothing about a thing that does not exist, and an old app hears no error', async () => {
    const gone = '00000000-0000-0000-0000-000000000000'
    for (const type of ['sticker', 'pack']) {
      await asAnon(db, "select public.report_content($1, $2, 'other', '')", [type, gone])
    }
    await asAnon(db, "select public.report_content('pack', $1, 'other', '')", [await sticker()])
    assert.equal((await one('select count(*)::int as n from public.reports')).n, 0)
    const id = await sticker({ status: 'hidden' })
    await asAnon(db, "select public.report_content('sticker', $1, 'other', '')", [id])
    assert.equal((await one('select count(*)::int as n from public.reports where target_id = $1', [id])).n, 1)
    await assert.rejects(asAnon(db, "select public.report_content('person', $1, 'other', '')", [gone]), /bad target/)
  })

  test('an old app still reports with the old function, and the clock runs for it too', async () => {
    const id = await sticker()
    await from('203.0.113.1')
    await asAnon(db, "select public.report_content('sticker', $1, 'other', '')", [id])
    const r = await one('select ticket, due_at, contact_email from public.reports')
    assert.match(r.ticket, TICKET)
    await later(25)
    assert.equal(await clock(), 1)
    assert.deepEqual(await state(id), { status: 'hidden', hidden_reason: 'report_24h' })
  })

  test('nobody looked: up at 23 hours, down after 24, the report still open; put back, it stays up', async () => {
    const id = await sticker()
    const { ticket } = await report(id)
    await later(23)
    assert.equal(await clock(), 0)
    assert.deepEqual(await state(id), up)
    await later(2)
    assert.equal(await clock(), 1)
    assert.deepEqual(await state(id), { status: 'hidden', hidden_reason: 'report_24h' })
    assert.deepEqual(await asAnon(db, 'select id from public.discover_stickers'), [])
    assert.equal((await one('select status from public.reports')).status, 'open')
    assert.equal((await asAnon(db, 'select state from public.report_status($1)', [ticket]))[0].state, 'down_for_now')
    await answer(ticket, 'keep')
    assert.deepEqual(await state(id), up)
    assert.equal(await clock(), 0, 'a closed report does nothing')
    assert.deepEqual(await state(id), up)
    assert.equal((await asAnon(db, 'select state from public.report_status($1)', [ticket]))[0].state, 'kept')
  })

  test('seen or answered in time: it stays up', async () => {
    const [seen, answered, off] = [await sticker(), await sticker(), await sticker()]
    const a = await report(seen)
    const b = await report(answered)
    assert.equal((await as(ADMIN, 'select public.mark_report_seen($1) as yes', [await idOf(a.ticket)]))[0].yes, true)
    await answer(b.ticket, 'answer', 'We are looking at it.')
    await assert.rejects(answer(b.ticket, 'answer', '  '), /write an answer/)
    await later(48)
    assert.equal(await clock(), 0)
    assert.deepEqual([await state(seen), await state(answered)], [up, up])
    await report(off)
    await later(48)
    await db.query(`update public.settings set value = value || '{"on": false}' where key = 'report_clock'`)
    assert.equal(await clock(), 0, 'switched off')
  })

  test('one person takes down at most 5 a day, a new account does not help; another person still can', async () => {
    const ids = []
    for (let i = 0; i < 8; i++) ids.push(await sticker())
    for (const id of ids.slice(0, 6)) await report(id)
    await db.query("select set_config('request.jwt.claim.sub', $1, false)", [PHONE])
    await report(ids[6])
    await db.query("select set_config('request.jwt.claim.sub', '', false)")
    await later(25)
    assert.equal(await clock(), 5)
    assert.equal(await clock(), 0, 'the rest wait for an admin')
    assert.equal((await one("select count(*)::int as n from public.stickers where status = 'published'")).n, 3)
    await report(ids[7], { ip: '203.0.113.9' })
    await later(25)
    assert.equal(await clock(), 1)
  })

  test('"sexual" and "minor" hide at once, within the same daily limit', async () => {
    const id = await sticker()
    await report(id, { reason: 'minor' })
    assert.deepEqual(await state(id), { status: 'hidden', hidden_reason: 'report_urgent' })
    const more = []
    for (let i = 0; i < 6; i++) {
      more.push(await sticker())
      await report(more[i], { reason: 'sexual' })
    }
    assert.equal((await one("select count(*)::int as n from public.stickers where status = 'published'")).n, 2)
    await db.query(`update public.settings set value = value || '{"urgent": false}' where key = 'report_clock'`)
    const later = await sticker()
    await report(later, { ip: '203.0.113.9', reason: 'minor' })
    assert.deepEqual(await state(later), up)
  })

  test('one sticker out of a reported pack, everywhere; the pack stays, and a pack left with two is hidden', async () => {
    const big = await pack(4)
    const small = await pack(2)
    const bad = big.inside[1]
    await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, 9)', [small.id, bad])
    const version = (await one('select version from public.packs where id = $1', [big.id])).version
    const { ticket } = await report(big.id, { type: 'pack' })
    await later(25)
    await clock()
    assert.equal((await state(big.id, 'packs')).status, 'hidden')
    await assert.rejects(answer(ticket, 'remove_sticker', '', await sticker()), /not in the reported pack/)
    await answer(ticket, 'remove_sticker', '', bad)
    assert.equal((await state(bad)).status, 'taken_down')
    assert.deepEqual(await state(big.id, 'packs'), up)
    assert.equal((await asAnon(db, 'select id from public.discover_pack_stickers($1)', [big.id])).length, 3)
    assert.ok((await one('select version from public.packs where id = $1', [big.id])).version > version)
    assert.deepEqual(await state(small.id, 'packs'), { status: 'hidden', hidden_reason: 'too_few' })
    assert.equal((await rows('select sha256 from public.takedowns')).length, 1, 'it cannot come back')
    await assert.rejects(answer(ticket, 'keep'), /closed already/)
  })

  test('which reports came from one person is forgotten a week later, but not while one is open', async () => {
    const closed = await report(await sticker())
    const open = await report(await sticker())
    await answer(closed.ticket, 'keep')
    await later(8 * 24)
    await db.query("update public.reports set due_at = now() + interval '1 day'")
    await clock()
    const kept = async (t) => (await one('select reporter_day is not null as yes from public.reports where ticket = $1', [t])).yes
    assert.deepEqual([await kept(closed.ticket), await kept(open.ticket)], [false, true])
  })

  test('take down and keep down close every report about the item', async () => {
    const [gone, down] = [await sticker(), await sticker()]
    const a = await report(gone)
    await report(gone, { ip: '203.0.113.2' })
    await answer(a.ticket, 'take_down')
    assert.equal((await state(gone)).status, 'taken_down')
    const b = await report(down)
    await assert.rejects(answer(b.ticket, 'keep_down'), /not hidden/)
    await assert.rejects(answer(b.ticket, 'explode'), /unknown action/)
    await later(25)
    await clock()
    await answer(b.ticket, 'keep_down')
    assert.equal((await state(down)).status, 'hidden')
    assert.deepEqual((await rows('select distinct status from public.reports')), [{ status: 'actioned' }])
  })

  test('the files of a taken down sticker can be found and deleted by an admin, and no others', async () => {
    const sound = (path) => ({ sound_path: path, sound_sha256: 'a'.repeat(64), sound_ms: 900, sound_format: 'opus' })
    const path = async (id) => (await one('select file_path from public.stickers where id = $1', [id])).file_path
    const alone = await sticker(sound('s/alone.ogg'))
    const twin = await sticker(sound('s/shared.ogg'))
    const live = await sticker(sound('s/shared.ogg'))
    for (const id of [alone, twin, live]) await db.query("insert into storage.objects (bucket_id, name) values ('stickers', $1)", [await path(id)])
    await db.exec("insert into storage.objects (bucket_id, name) values ('sounds', 's/alone.ogg'), ('sounds', 's/shared.ogg')")
    assert.deepEqual(await as(ADMIN, 'select * from public.taken_down_files()'), [])
    for (const id of [alone, twin]) await as(ADMIN, "select public.take_down('sticker', $1, 'copyright')", [id])
    const pictures = [await path(alone), await path(twin)].sort()
    assert.deepEqual(await as(ADMIN, 'select * from public.taken_down_files()'),
      [{ bucket: 'sounds', name: 's/alone.ogg' }, ...pictures.map((name) => ({ bucket: 'stickers', name }))])
    assert.deepEqual(await as(PHONE, 'delete from storage.objects returning name'), [])
    const deleted = await as(ADMIN, "delete from storage.objects where bucket_id = 'stickers' returning name")
    assert.deepEqual(deleted.map((r) => r.name).sort(), pictures)
    assert.deepEqual(await rows("select name from storage.objects where bucket_id = 'stickers'"), [{ name: await path(live) }])
  })

  test('mails: queued with the number, sent once through the real script, at most 3 to one address, codes keep their room', async () => {
    const SECRET = 'a1'.repeat(32)
    await db.exec(`create schema vault; create table vault.decrypted_secrets (name text, decrypted_secret text);
      insert into vault.decrypted_secrets values ('gmail_sender_url', 'https://script.google.com/macros/s/AKfy_test-1/exec'), ('gmail_sender_secret', '${SECRET}');
      create schema net; create table net.posted (id bigint generated always as identity, url text, body jsonb);
      create function net.http_post(url text, body jsonb, timeout_milliseconds int) returns bigint language sql as
        $$ insert into net.posted(url, body) values (url, body) returning id $$;`)
    const id = await sticker()
    const { ticket } = await report(id, { mail: 'maker@example.test' })
    await clock()
    assert.equal((await rows('select * from net.posted')).length, 0, 'off until the new script is deployed')
    await db.query(`update public.settings set value = value || '{"mail": true}' where key = 'report_clock'`)
    assert.equal(await answer(ticket, 'keep', 'It follows our rules, so it stays.'), 1)
    await clock()
    await clock()
    const posts = await rows('select body from net.posted order by id')
    assert.equal(posts.length, 2, 'received and answer, each once')

    const sent = [], seen = new Map()
    const context = {
      Utilities: { Charset: { UTF_8: 'utf8' }, computeHmacSha256Signature: (t, k) => [...createHmac('sha256', k).update(t, 'utf8').digest()].map((b) => (b > 127 ? b - 256 : b)) },
      MailApp: { sendEmail: (m) => sent.push(m) },
      CacheService: { getScriptCache: () => ({ get: (k) => seen.get(k) ?? null, put: (k, v) => seen.set(k, v) }) },
      PropertiesService: { getScriptProperties: () => ({ getProperty: () => SECRET }) },
      LockService: { getScriptLock: () => ({ waitLock() {}, releaseLock() {} }) },
    }
    vm.runInNewContext(readFileSync(new URL('../../../tools/gmail-sender/Code.gs', import.meta.url), 'utf8'), context)
    for (const { body } of posts) assert.deepEqual({ ...context.handle(JSON.stringify(body), Date.now() / 1000) }, { ok: true })
    assert.deepEqual(sent.map((m) => m.to), ['maker@example.test', 'maker@example.test'])
    assert.ok(sent.every((m) => m.subject.includes(ticket) && m.body.includes(ticket)))
    assert.ok(sent.some((m) => m.body.includes('so it stays')))

    for (let i = 0; i < 4; i++) await report(await sticker(), { mail: 'Maker@example.test' })
    await clock()
    assert.equal((await rows('select * from net.posted')).length, 3, 'one address: 3 a day')
    await db.exec("insert into public.auth_email_sends(sent_at) select now() - interval '3 hours' from generate_series(1, 50)")
    await report(await sticker(), { mail: 'other@example.test' })
    await clock()
    assert.equal((await rows('select * from net.posted')).length, 3, 'the rest of the day belongs to sign-in codes')

    await db.exec("update public.reports set resolved_at = now() - interval '31 days' where status <> 'open'")
    await clock()
    assert.equal((await one('select contact_email from public.reports where ticket = $1', [ticket])).contact_email, null)
  })
})
