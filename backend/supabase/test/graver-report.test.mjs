// The same person reports the same thing again, and this time it is worse (20261231000001): the graver reason reaches the
// admin and hides the item as a first report would; a milder one lowers nothing; and what they wrote is kept.
import assert from 'node:assert/strict'
import { after, before, beforeEach, describe, test } from 'node:test'
import { asAnon, project } from './project.mjs'

const ADMIN = '00000000-0000-4000-8000-0000000000ad'
const HOME = '203.0.113.1'
const OTHER = '203.0.113.9'

describe('a second report about the same thing', () => {
  let db
  let n = 0
  const rows = async (sql, params = []) => (await db.query(sql, params)).rows
  const one = async (sql, params = []) => (await rows(sql, params))[0]
  async function asAdmin(sql, params = []) {
    await db.exec('set role authenticated')
    await db.query("select set_config('request.jwt.claim.sub', $1, false)", [ADMIN])
    try {
      return (await db.query(sql, params)).rows
    } finally {
      await db.query("select set_config('request.jwt.claim.sub', '', false)")
      await db.exec('reset role')
    }
  }
  async function sticker() {
    n += 1
    return (await one(`insert into public.stickers (recipe, kind, file_path, sha256, bytes, status)
      values ('caption', 'static', $1, $2, 1000, 'published') returning id`, [`g/${n}.webp`, n.toString(16).padStart(64, '0')])).id
  }
  const from = (ip) => db.query("select set_config('request.headers', $1, false)", [JSON.stringify({ 'cf-connecting-ip': ip })])
  async function report(id, reason, { ip = HOME, details = '', mail = null } = {}) {
    await from(ip)
    return (await asAnon(db, "select * from public.submit_report('sticker', $1, $2, $3, $4)", [id, reason, details, mail]))[0]
  }
  async function oldReport(id, reason, ip = HOME) {
    await from(ip)
    await asAnon(db, "select public.report_content('sticker', $1, $2, '')", [id, reason])
  }
  const set = (value) => db.query("update public.settings set value = value || $1 where key = 'report_clock'", [JSON.stringify(value)])
  const later = (hours) => db.query('update public.reports set due_at = due_at - make_interval(hours => $1), created_at = created_at - make_interval(hours => $1)', [hours])
  const clock = async () => (await one('select public.run_report_clock() as n')).n
  const state = (id) => one('select status, hidden_reason from public.stickers where id = $1', [id])
  const saved = (ticket) => one('select reason, details, status, first_seen_at, due_at, took_down_at, contact_email from public.reports where ticket = $1', [ticket])
  const up = { status: 'published', hidden_reason: null }
  const urgent = { status: 'hidden', hidden_reason: 'report_urgent' }

  before(async () => {
    db = await project()
    await db.query("insert into auth.users (id, email) values ($1, 'mod@example.test')", [ADMIN])
    await db.query("insert into public.admins (user_id, email) values ($1, 'mod@example.test')", [ADMIN])
  })
  after(() => db.close())
  beforeEach(async () => {
    await db.exec('truncate public.reports, public.stickers, public.takedowns cascade')
    await set({ on: true, hours: 24, per_person: 5, urgent: true, mail: false })
  })

  test('"Something else", then "Involves a child": hidden at once, same number, both texts for the admin', async () => {
    for (const reason of ['minor', 'sexual']) {
      const id = await sticker()
      const first = await report(id, 'other', { details: 'looks odd' })
      assert.deepEqual(await state(id), up)
      const second = await report(id, reason, { details: 'that is a real child' })
      assert.equal(second.ticket, first.ticket)
      assert.deepEqual(await state(id), urgent, reason)
      const r = await saved(first.ticket)
      assert.equal(r.reason, reason)
      assert.ok(r.took_down_at)
      assert.match(r.details, /^that is a real child .*other.*looks odd/)
      assert.equal((await rows('select id from public.reports where target_id = $1', [id])).length, 1)
      assert.equal((await asAnon(db, 'select state from public.report_status($1)', [first.ticket]))[0].state, 'down_for_now')
    }
  })

  test('"Involves a child" is above "sexual", and a milder repeat lowers nothing', async () => {
    await set({ urgent: false })
    const id = await sticker()
    const { ticket } = await report(id, 'sexual', { details: 'one' })
    await report(id, 'minor', { details: 'two' })
    assert.equal((await saved(ticket)).reason, 'minor')
    for (const reason of ['sexual', 'other', 'minor']) assert.equal((await report(id, reason)).ticket, ticket)
    const r = await saved(ticket)
    assert.equal(r.reason, 'minor')
    assert.match(r.details, /two.*sexual.*one/)

    await set({ urgent: true })
    const other = await sticker()
    await report(other, 'minor')
    await report(other, 'other', { details: 'and it is ugly' })
    assert.deepEqual(await state(other), urgent)
    assert.equal((await one('select reason from public.reports where target_id = $1', [other])).reason, 'minor')
  })

  test('urgent switched off: it stays up, the admin gets the graver reason and a new 24 hours even if they had looked', async () => {
    await set({ urgent: false })
    const id = await sticker()
    const { ticket } = await report(id, 'other')
    await asAdmin('select public.mark_report_seen(id) from public.reports where ticket = $1', [ticket])
    await later(30)
    const again = await report(id, 'minor')
    assert.deepEqual(await state(id), up)
    const r = await saved(ticket)
    assert.deepEqual([r.reason, r.first_seen_at], ['minor', null])
    assert.ok(Math.abs(r.due_at - Date.now() - 24 * 3600e3) < 60e3)
    assert.deepEqual(again.due_at, r.due_at)
    assert.equal(await clock(), 0)
    await later(25)
    assert.equal(await clock(), 1)
    assert.equal((await state(id)).status, 'hidden')
  })

  test('a clock that is still running is not set back', async () => {
    await set({ urgent: false })
    const id = await sticker()
    const first = await report(id, 'other')
    await later(20)
    const again = await report(id, 'sexual')
    assert.ok(first.due_at - again.due_at > 19 * 3600e3, 'the time they were promised first')
  })

  test('the daily limit counts for it as for a first report, on the day it is made', async () => {
    const id = await sticker()
    const { ticket } = await report(id, 'other')
    await db.query("update public.reports set reporter_day = repeat('0', 64)") // written yesterday
    for (let i = 0; i < 5; i++) await report(await sticker(), 'minor')
    await report(id, 'minor')
    assert.deepEqual(await state(id), up, 'this address has hidden five things today')
    assert.equal((await saved(ticket)).reason, 'minor', 'the admin still sees it')
    const more = await sticker()
    await report(more, 'other', { ip: OTHER })
    await report(more, 'minor', { ip: OTHER })
    assert.deepEqual(await state(more), urgent)

    // What a report has hidden already stays on the day it did so: saying it is graver does not make room for more.
    const used = async () => (await one('select count(*)::int as n from public.reports where took_down_at is not null and reporter_day = $1', ['0'.repeat(64)])).n
    await db.query("update public.reports set reporter_day = repeat('0', 64) where reason = 'minor' and took_down_at is not null")
    const before = await used()
    const hidden = await one("select target_id as id from public.reports where took_down_at is not null and target_id <> $1", [more])
    await db.query("update public.reports set reason = 'other' where target_id = $1", [hidden.id])
    await report(hidden.id, 'minor')
    assert.equal(await used(), before)
  })

  test('already hidden or taken down: the reason is raised and nothing else changes', async () => {
    const [hidden, gone] = [await sticker(), await sticker()]
    const a = await report(hidden, 'other')
    const b = await report(gone, 'other')
    await db.query("update public.stickers set status = 'hidden', hidden_reason = 'reports', hidden_at = now() where id = $1", [hidden])
    await db.query("update public.stickers set status = 'taken_down' where id = $1", [gone])
    await report(hidden, 'minor')
    await report(gone, 'minor')
    assert.deepEqual(await state(hidden), { status: 'hidden', hidden_reason: 'reports' })
    assert.deepEqual(await state(gone), { status: 'taken_down', hidden_reason: null })
    for (const { ticket } of [a, b]) {
      const r = await saved(ticket)
      assert.deepEqual([r.reason, r.status, r.took_down_at], ['minor', 'open', null])
    }
  })

  test('with an address for the answer: it is kept, one mail says it arrived; another address gets its own number', async () => {
    const id = await sticker()
    const { ticket } = await report(id, 'other')
    assert.equal((await report(id, 'minor', { mail: 'maker@example.test' })).ticket, ticket)
    assert.deepEqual(await state(id), urgent)
    assert.equal((await saved(ticket)).contact_email, 'maker@example.test')
    await report(id, 'minor', { mail: 'maker@example.test' })
    assert.deepEqual(await rows('select kind from public.report_mails'), [{ kind: 'received' }])

    const next = await sticker()
    const mine = await report(next, 'other', { mail: 'maker@example.test' })
    const theirs = await report(next, 'minor', { mail: 'other@example.test' })
    assert.notEqual(theirs.ticket, mine.ticket)
    assert.deepEqual(await state(next), urgent)
  })

  test('what they write the second time is kept, whatever the reason, and never longer than 500', async () => {
    const id = await sticker()
    const { ticket } = await report(id, 'other', { details: 'bad quality' })
    await report(id, 'other', { details: 'bad quality' })
    assert.equal((await saved(ticket)).details, 'bad quality', 'the same words once')
    await report(id, 'copyright', { details: 'this is my drawing' })
    let r = await saved(ticket)
    assert.equal(r.reason, 'other')
    assert.match(r.details, /^bad quality .*copyright.*this is my drawing/)
    await report(id, 'sexual', { details: 'x'.repeat(600) })
    r = await saved(ticket)
    assert.equal(r.reason, 'sexual')
    assert.ok(r.details.length <= 500)
    assert.match(r.details, /xxx.*other.*bad quality/)
    assert.deepEqual(await state(id), urgent)
  })

  test('fifty harmless reports in an hour do not keep out a grave one, through either function', async () => {
    for (const send of [report, oldReport]) {
      const id = await sticker()
      for (let i = 0; i < 51; i++) await oldReport(id, 'other')
      await assert.rejects(report(id, 'other', { ip: OTHER }), /too many reports/)
      if (send === oldReport) await send(id, 'minor', OTHER)
      else await send(id, 'minor', { ip: OTHER })
      assert.deepEqual(await state(id), urgent, send.name)
    }
  })

  test('a report about nothing is not kept', async () => {
    await oldReport('00000000-0000-4000-8000-000000000999', 'other')
    assert.deepEqual(await rows('select id from public.reports'), [])
  })
})
