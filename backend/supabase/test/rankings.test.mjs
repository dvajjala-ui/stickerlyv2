// Rankings (20261224000003): top_stickers and top_packs, built by refresh_sticker_uses() from the anonymous daily uses
// and the likes. Every read runs with the phones' anonymous key.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { after, before, beforeEach, describe, test } from 'node:test'
import { asAnon, migrations, project } from './project.mjs'

const MIGRATION = '20261224000003_rankings.sql'
let db
let n = 0
let accounts = []

// Later stickers and packs are newer.
async function sticker(extra = {}) {
  n += 1
  const row = {
    recipe: 'caption', kind: 'static', rating: 'general', category: 'funny', caption: `Sticker ${n}`, file_path: `r/${n}.webp`,
    sha256: n.toString(16).padStart(64, '0'), bytes: 1000, status: 'published',
    published_at: new Date(Date.UTC(2026, 10, 1, 0, n)).toISOString(), ...extra,
  }
  const columns = Object.keys(row)
  const { rows } = await db.query(
    `insert into public.stickers (${columns.join(', ')}) values (${columns.map((_, i) => `$${i + 1}`).join(', ')}) returning id`, Object.values(row))
  return rows[0].id
}

async function pack(title, stickers, extra = {}) {
  const row = { title, kind: 'static', rating: 'general', category: 'funny', status: 'published', ...extra }
  const columns = Object.keys(row)
  const { rows } = await db.query(
    `insert into public.packs (${columns.join(', ')}) values (${columns.map((_, i) => `$${i + 1}`).join(', ')}) returning id`, Object.values(row))
  for (const [i, id] of stickers.entries()) {
    await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [rows[0].id, id, i])
  }
  return rows[0].id
}

/** `people` different callers used the sticker on the day `ago` days back. */
const used = (id, people, ago = 0, kind = 'save') => db.query(
  `insert into public.sticker_uses (sticker_id, day, kind, who)
   select $1::uuid, current_date - $3::int, $4, md5($1::uuid::text || g || $3::int) from generate_series(1, $2::int) g on conflict do nothing`, [id, people, ago, kind])

async function liked(id, people, ago = 0) {
  while (accounts.length < people) accounts.push((await db.query('insert into public.sync_accounts default values returning id')).rows[0].id)
  for (const account of accounts.slice(0, people)) {
    await db.query(`insert into public.sticker_likes (sticker_id, account_id, created_at) values ($1, $2, now() - make_interval(days => $3))`, [id, account, ago])
  }
}

const refresh = () => db.query('select public.refresh_sticker_uses()')
const top = async (args = '') => (await asAnon(db, `select id from public.top_stickers(${args})`)).map((r) => r.id)
const topPacks = async (args = '') => (await asAnon(db, `select id from public.top_packs(${args})`)).map((r) => r.id)

describe('rankings', () => {
  before(async () => { db = await project() })
  after(() => db.close())
  beforeEach(async () => {
    await db.exec('truncate public.stickers, public.packs, public.sync_accounts cascade')
    accounts = []
  })

  test('stickers are ordered by uses plus likes, and a tie goes to the fresher one', async () => {
    const [older, newer, first] = [await sticker(), await sticker(), await sticker()]
    await used(older, 6)
    await used(newer, 4); await liked(newer, 2)      // 6 points as well
    await used(first, 5); await liked(first, 3)
    await refresh()
    assert.deepEqual(await top(), [first, newer, older])
    assert.deepEqual(await top('7, false, null, 2'), [first, newer], 'max_rows')
  })

  test('one tap, or one fan, never makes a number 1', async () => {
    const [tap, fan, few, likedByTwo, enough] = [await sticker(), await sticker(), await sticker(), await sticker(), await sticker()]
    await used(tap, 1)
    for (let day = 0; day < 7; day++) await used(fan, 1, day)     // 7 points, but it may be the same person every day
    await used(few, 4)                                             // four people, below the 5 points
    await used(likedByTwo, 1, 1); await used(likedByTwo, 1, 2); await used(likedByTwo, 1, 3); await liked(likedByTwo, 2)
    await used(enough, 5)
    await refresh()
    assert.deepEqual(new Set(await top()), new Set([likedByTwo, enough]))
  })

  test('the caller who saves, shares and adds one sticker on a day is one person', async () => {
    const id = await sticker()
    for (const kind of ['save', 'share', 'whatsapp']) await used(id, 2, 0, kind)
    await refresh()
    const { rows } = await db.query('select points_7d, people_7d from public.sticker_popularity where sticker_id = $1', [id])
    assert.deepEqual(rows, [{ points_7d: 2, people_7d: 2 }])
    assert.deepEqual(await top(), [])
  })

  test('the 7 and 30 day windows', async () => {
    const [now, earlier, gone] = [await sticker(), await sticker(), await sticker()]
    await used(now, 5, 6)
    await used(earlier, 9, 7); await liked(earlier, 1, 20)
    await used(gone, 9, 30); await liked(gone, 5, 31)
    await refresh()
    assert.deepEqual(await top(), [now])
    assert.deepEqual(await top('30'), [earlier, now])
    assert.deepEqual(await top('null'), [now], 'no window means the week')
    assert.deepEqual(await top('12'), [now], 'anything under 30 is the week')
    assert.equal((await db.query('select points_30d from public.sticker_popularity where sticker_id = $1', [earlier])).rows[0].points_30d, 10)
  })

  test('18+ rows only for a caller that asks for them, and only published rows for anyone', async () => {
    const [plain, spicy, hidden, moving] = [await sticker(), await sticker({ rating: 'adult' }), await sticker(), await sticker({ kind: 'animated' })]
    await used(plain, 5); await used(spicy, 9); await used(hidden, 9); await used(moving, 6)
    await refresh()
    await db.query(`update public.stickers set status = 'hidden' where id = $1`, [hidden])   // after the refresh: gone at once
    assert.deepEqual(await top(), [moving, plain])
    assert.deepEqual(await top('7, null'), [moving, plain])
    assert.deepEqual(await top('7, true'), [spicy, moving, plain])
    assert.deepEqual(await top(`7, true, 'animated'`), [moving])
  })

  test('packs are ranked by their average sticker: neither size nor one hit decides', async () => {
    const make = (count) => Promise.all(Array.from({ length: count }, () => sticker()))
    const [small, big, hit, single, quiet] = [await make(3), await make(10), await make(3), await make(3), await make(3)]
    const packs = {
      small: await pack('Small', small), big: await pack('Big', big), hit: await pack('Hit', hit),
      single: await pack('Single', single), quiet: await pack('Quiet', quiet),
    }
    for (const id of small) await used(id, 4)          // 12 points over 3 stickers
    for (const id of big) await used(id, 2)            // 20 points over 10: more in all, less on average
    await used(hit[0], 30); await used(hit[1], 1)      // one hit carries a pack only so far
    await used(single[0], 50)                          // one sticker people like is not a pack people like
    await used(quiet[0], 2); await used(quiet[1], 2)   // too little to rank
    await refresh()
    assert.deepEqual(await topPacks(), [packs.small, packs.hit, packs.big])
    assert.deepEqual(await topPacks('30, false, null, 1'), [packs.small])
  })

  test('an 18+ pack needs the opt-in, and an 18+ sticker lends a general pack nothing', async () => {
    const adult = [await sticker({ rating: 'adult' }), await sticker({ rating: 'adult' }), await sticker({ rating: 'adult' })]
    const plain = [await sticker(), await sticker(), await sticker()]
    for (const id of adult) await used(id, 5)
    const spicy = await pack('Spicy', adult, { rating: 'adult' })
    await pack('Mixed', [...plain, ...adult])
    await pack('Draft', plain, { status: 'draft' })
    await refresh()
    assert.deepEqual(await topPacks(), [])
    assert.deepEqual(await topPacks('7, true'), [spicy])
  })

  test('a like that is taken back leaves the ranking', async () => {
    const id = await sticker()
    await used(id, 3); await liked(id, 2)
    await refresh()
    assert.deepEqual(await top(), [id])
    await db.query('delete from public.sticker_likes')
    await refresh()
    assert.deepEqual(await top(), [])
  })

  test('the row a phone gets is the row of the feed, and the counts stay private', async () => {
    const id = await sticker()
    await used(id, 5)
    await refresh()
    const [row] = await asAnon(db, 'select * from public.top_stickers()')
    assert.deepEqual(row, (await asAnon(db, 'select * from public.discover_stickers where id = $1', [id]))[0])
    await assert.rejects(asAnon(db, 'select * from public.sticker_popularity'), /permission denied/)
    await assert.rejects(asAnon(db, 'select public.refresh_sticker_uses()'), /permission denied/)
  })

  test('counting keeps its limits, and the migration applies twice', async () => {
    const id = await sticker()
    await used(id, 1000)
    await db.query(`select set_config('request.headers', '{"x-forwarded-for":"198.51.100.7"}', false)`)
    await asAnon(db, `select public.count_sticker_use($1, 'save')`, [id])
    const { rows } = await db.query('select count(*)::int as n from public.sticker_uses where sticker_id = $1', [id])
    assert.equal(rows[0].n, 1000, 'the 1000 a day guard is unchanged')
    await db.exec(readFileSync(join(migrations, MIGRATION), 'utf8'))
    await refresh()
    assert.deepEqual(await top(), [id])
  })
})
