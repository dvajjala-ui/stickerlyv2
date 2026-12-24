// Discover read functions (20261208000001): search_stickers_v2, search_packs, related_packs, related_stickers,
// pack_previews. One small catalogue is built once; every check runs with the phones' anonymous key AND as the
// database owner (no RLS), so the functions' own published / adult filters are proven, not just the policies.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { after, before, describe, test } from 'node:test'
import { asAnon, migrations, project } from './project.mjs'

const MIGRATION = '20261208000001_discover_search_related.sql'
const NOBODY = '00000000-0000-4000-8000-00000000dead'

let n = 0
// Later stickers are newer (published_at is the tie-break in every ranking).
async function sticker(db, caption, tags = [], extra = {}) {
  n += 1
  const status = extra.status ?? 'published'
  const row = {
    recipe: 'caption', kind: 'static', rating: 'general', category: 'funny', caption, tags,
    file_path: `discover/${n}.webp`, sha256: `d${n.toString(16).padStart(63, '0')}`, bytes: 1000, status,
    published_at: status === 'published' ? new Date(Date.UTC(2026, 11, 1, 0, n)).toISOString() : null, ...extra,
  }
  const columns = Object.keys(row)
  const { rows } = await db.query(
    `insert into public.stickers (${columns.join(', ')}) values (${columns.map((_, i) => `$${i + 1}`).join(', ')}) returning id, file_path`,
    Object.values(row))
  return rows[0].id
}

// items: sticker ids (position = index) or [id, position] pairs.
async function pack(db, title, items, extra = {}) {
  const row = { title, kind: 'static', rating: 'general', category: 'funny', status: 'published', ...extra }
  const columns = Object.keys(row)
  const { rows } = await db.query(
    `insert into public.packs (${columns.join(', ')}) values (${columns.map((_, i) => `$${i + 1}`).join(', ')}) returning id`,
    Object.values(row))
  for (const [i, item] of items.entries()) {
    const [id, position] = Array.isArray(item) ? item : [item, i]
    await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [rows[0].id, id, position])
  }
  return rows[0].id
}

// Same call as anon and as the owner; both must agree.
async function both(db, sql, params = []) {
  const anon = await asAnon(db, sql, params)
  const owner = (await db.query(sql, params)).rows
  assert.deepEqual(owner, anon, `owner and anon disagree: ${sql}`)
  return anon
}
const ids = async (db, sql, params) => (await both(db, sql, params)).map((r) => r.id)
const sorted = (list) => [...list].sort()

describe('discover search, related and previews', () => {
  let db
  const s = {}
  const p = {}
  const path = {}

  before(async () => {
    db = await project()
    const { rows: [source] } = await db.query(
      `insert into public.source_images (sha256, storage_path, mime, bytes, site)
       values ($1, 'sources/drama.jpg', 'image/jpeg', 100, 'imgflip') returning id`, ['a'.repeat(64)])

    s.dq1 = await sticker(db, 'Full on drama queen', ['drama', 'queen', 'overacting'], { source_id: source.id })
    s.dq2 = await sticker(db, 'Drama mat kar yaar', ['drama', 'angry'])
    s.dq3 = await sticker(db, 'Itna drama kyun', ['drama', 'queen'], { category: 'reactions' })
    s.dqAnim = await sticker(db, 'Drama dance', ['drama', 'dance'], { kind: 'animated' })
    s.off1 = await sticker(db, 'Monday office mood', ['office', 'monday'], { category: 'office' })
    s.off2 = await sticker(db, 'Boss is calling', ['office', 'boss'], { category: 'office' })
    s.off3 = await sticker(db, 'Salary kab aayegi', ['office', 'salary'], { category: 'office' })
    s.offDrama = await sticker(db, 'Office politics', ['office', 'drama'], { category: 'office' })
    s.chai = []
    for (let i = 0; i < 3; i++) s.chai.push(await sticker(db, `Chai break ${i}`, ['chai'], { category: 'hinglish' }))
    s.fest = []
    for (let i = 0; i < 3; i++) s.fest.push(await sticker(db, `Happy Diwali ${i}`, ['diwali', 'festival'], { category: 'festivals' }))
    s.funnyPlain = await sticker(db, 'Bas kar pagle', ['rona'])
    s.sameSource = await sticker(db, 'Kya baat hai', ['wah'], { category: 'hinglish', source_id: source.id })
    s.angy = await sticker(db, 'Angy boi', ['angy'], { category: 'reactions' })
    s.blues = await sticker(db, 'Sunday blues', ['sunday'], { category: 'hinglish' })
    s.adult = []
    for (let i = 0; i < 3; i++) s.adult.push(await sticker(db, `Raat ka drama ${i}`, ['drama', 'spicy'], { rating: 'adult' }))
    s.unpublished = {}
    for (const status of ['draft', 'held', 'hidden', 'rejected', 'taken_down']) {
      s.unpublished[status] = await sticker(db, `Drama queen ${status}`, ['drama', 'queen'], { status, source_id: source.id })
    }
    s.big = []
    for (let i = 0; i < 10; i++) s.big.push(await sticker(db, `Filler ${i}`, [], { category: 'bulk' }))
    for (const { id, file_path } of (await db.query('select id, file_path from public.stickers')).rows) path[id] = file_path

    // A hidden sticker sits at position 1, so the visible positions are 0, 2, 3.
    p.drama = await pack(db, 'Drama Queens', [s.dq1, s.unpublished.hidden, s.dq2, s.dq3], { series: 'topic:drama' })
    p.dramaAnim = await pack(db, 'Drama Queens Moving', [s.dqAnim, s.dq2, s.dq3], { series: 'topic:drama', kind: 'animated' })
    p.office = await pack(db, 'Office Ke Dukh', [[s.off1, 3], [s.off2, 1], [s.off3, 2], [s.offDrama, 0]],
      { category: 'office', series: 'topic:office', description: 'Monday blues at work' })
    p.chai = await pack(db, 'Chai Break', s.chai)
    p.fest = await pack(db, 'Diwali Dhamaka', s.fest, { category: 'festivals' })
    p.adult = await pack(db, '18+ Raat Ka Drama', s.adult, { rating: 'adult', series: 'topic:drama' })
    // A general pack that wrongly holds an adult sticker first (the W2 case).
    p.mixed = await pack(db, 'Mixed Bag', [s.adult[0], ...s.fest], { category: 'memes' })
    p.small = await pack(db, 'Drama Shorts', [s.dq1, s.dq2])
    // Volume 2 of the drama series with nothing else in common: another category, no shared tag, no "drama" text.
    p.nautanki = await pack(db, 'Nautanki Returns', [...s.chai, s.blues], { series: 'topic:drama', volume: 2, category: 'reactions' })
    // Ten plain stickers, then the other unpublished "drama queen" ones: they must not make this pack match anything.
    p.big = await pack(db, 'Big Pack', [...s.big, s.unpublished.draft, s.unpublished.held, s.unpublished.rejected,
      s.unpublished.taken_down], { category: 'bulk' })
    // Unpublished packs: the chai sticker in them must not become a pack mate of the drama ones.
    p.unpublished = {}
    for (const status of ['draft', 'hidden', 'archived', 'taken_down']) {
      p.unpublished[status] = await pack(db, `Drama Queens ${status}`, [s.dq1, s.dq2, s.dq3, s.chai[0]], { status, description: 'drama' })
    }
  })
  after(async () => { await db.close() })

  const dramaGeneral = () => sorted([s.dq1, s.dq2, s.dq3, s.dqAnim, s.offDrama])

  test('search_stickers_v2 finds what search_stickers finds, in the same order, published general rows only', async () => {
    const v2 = await ids(db, `select id from public.search_stickers_v2('drama')`)
    assert.deepEqual(sorted(v2), dramaGeneral())
    assert.deepEqual(v2, await ids(db, `select id from public.search_stickers('drama', false, 60)`), 'same ranking as v1')
    const withAdult = await ids(db, `select id from public.search_stickers_v2('drama', true)`)
    assert.deepEqual(sorted(withAdult), sorted([...dramaGeneral(), ...s.adult]))
    assert.deepEqual(withAdult, await ids(db, `select id from public.search_stickers('drama', true, 60)`))
    // The result is a discover_stickers row, and PostgREST's named parameters resolve.
    const [row] = await both(db, `select * from public.search_stickers_v2(q => $1, include_adult => false,
      p_category => $2, p_kind => $3, max_rows => 10, p_offset => 0)`, ['queen', 'funny', 'static'])
    const [view] = await asAnon(db, 'select * from public.discover_stickers where id = $1', [s.dq1])
    assert.deepEqual(row, view)
    // A null include_adult is not a yes.
    assert.deepEqual(sorted(await ids(db, `select id from public.search_stickers_v2('drama', null)`)), dramaGeneral())
  })

  test('search_stickers_v2 filters by category and kind, and pages with an offset', async () => {
    const search = (category, kind, adult = false) =>
      ids(db, 'select id from public.search_stickers_v2($1, $2, $3, $4)', ['drama', adult, category, kind])
    assert.deepEqual(await search('office', null), [s.offDrama])
    assert.deepEqual(await search(null, 'animated'), [s.dqAnim])
    assert.deepEqual(sorted(await search('funny', 'static')), sorted([s.dq1, s.dq2]))
    assert.deepEqual(sorted(await search('funny', 'static', true)), sorted([s.dq1, s.dq2, ...s.adult]))
    assert.deepEqual(sorted(await search(' Funny ', '')), sorted([s.dq1, s.dq2, s.dqAnim]), 'blank = no filter, case and spaces ignored')
    assert.deepEqual(await search('festivals', null), [])
    assert.deepEqual(await search(null, 'video'), [], 'an unknown kind matches nothing')

    const all = await ids(db, `select id from public.search_stickers_v2('drama', true)`)
    assert.equal(all.length, 8)
    const pages = []
    for (const offset of [0, 3, 6, 9]) {
      pages.push(await ids(db, `select id from public.search_stickers_v2('drama', true, null, null, 3, $1)`, [offset]))
    }
    assert.deepEqual(pages.map((page) => page.length), [3, 3, 2, 0])
    assert.deepEqual(pages.flat(), all, 'pages join up with no repeats or gaps')
  })

  test('search_stickers_v2 forgives one dropped letter and ranks exact matches first', async () => {
    assert.deepEqual(await ids(db, `select id from public.search_stickers('drma', false, 60)`), [], 'v1 misses the typo')
    assert.deepEqual(sorted(await ids(db, `select id from public.search_stickers_v2('drma')`)), dramaGeneral())
    assert.deepEqual(sorted(await ids(db, `select id from public.search_stickers_v2('drma', true)`)),
      sorted([...dramaGeneral(), ...s.adult]), 'the typo arm obeys the adult guard too')
    assert.deepEqual(await ids(db, `select id from public.search_stickers_v2('drma', false, 'office')`), [s.offDrama])
    assert.deepEqual(await ids(db, `select id from public.search_stickers_v2('angy')`), [s.angy, s.dq2], '"angy" itself, then "angry"')
    assert.deepEqual(await ids(db, `select id from public.search_stickers_v2('ofice politcs')`), [s.offDrama])
    // Not a licence to match anything: a different word stays out.
    assert.deepEqual(await ids(db, `select id from public.search_stickers_v2('drum')`), [])
    assert.deepEqual(await ids(db, `select id from public.search_stickers_v2('xyzzy')`), [])
  })

  test('search inputs are bounded and wildcards are not interpreted', async () => {
    for (const fn of ['search_stickers_v2', 'search_packs']) {
      for (const q of ['', '   ', null, 'x'.repeat(81), '%', '_', '%_%', '\\', '%\\']) {
        assert.deepEqual(await both(db, `select id from public.${fn}($1, true)`, [q]), [], `${fn}(${JSON.stringify(q)})`)
      }
      assert.deepEqual(await both(db, `select id from public.${fn}($1, true)`, ['x'.repeat(80)]), [])
    }
    // The same matching query at exactly 80 characters and at 81 (extra spaces change nothing but the length).
    const padded = (extra) => `drama${' '.repeat(1 + extra)}${Array(12).fill('drama').join(' ')}`
    assert.deepEqual([padded(3).length, padded(4).length], [80, 81])
    assert.deepEqual(sorted(await ids(db, 'select id from public.search_stickers_v2($1)', [padded(3)])), dramaGeneral())
    assert.deepEqual(await ids(db, 'select id from public.search_stickers_v2($1)', [padded(4)]), [], '81 characters: nothing')
    assert.deepEqual(await ids(db, 'select id from public.search_packs($1)', [padded(3)]), [p.drama, p.dramaAnim, p.office])
    assert.deepEqual(await ids(db, 'select id from public.search_packs($1)', [padded(4)]), [], '81 characters: nothing')
    assert.deepEqual(sorted(await ids(db, `select id from public.search_stickers_v2('  dra%  ')`)), dramaGeneral(), 'trimmed, % dropped')
    assert.deepEqual(sorted(await ids(db, `select id from public.search_stickers_v2('dra\\_ma')`)), dramaGeneral())
    assert.equal((await ids(db, `select id from public.search_stickers_v2('drama', true, null, null, 0)`)).length, 1)
    assert.equal((await ids(db, `select id from public.search_stickers_v2('drama', true, null, null, -7, -7)`)).length, 1)
    assert.equal((await ids(db, `select id from public.search_stickers_v2('drama', true, null, null, null, null)`)).length, 8)
    assert.equal((await ids(db, `select id from public.search_packs('drama', true, null, null, 0)`)).length, 1)
    assert.equal((await ids(db, `select id from public.search_packs('drama', true, null, null, null)`)).length, 4)
  })

  test('search_packs matches title, description and member stickers; title matches come first', async () => {
    assert.deepEqual(await ids(db, `select id from public.search_packs('drama')`), [p.drama, p.dramaAnim, p.office],
      'two titles, then the pack that only holds a drama sticker; hidden, draft, archived, taken-down, adult and 2-sticker packs stay out')
    const withAdult = await ids(db, `select id from public.search_packs('drama', true)`)
    assert.deepEqual(sorted(withAdult.slice(0, 3)), sorted([p.drama, p.dramaAnim, p.adult]))
    assert.equal(withAdult[3], p.office)
    assert.deepEqual(await ids(db, `select id from public.search_packs('blues')`), [p.office, p.nautanki],
      'the description match, then the pack that only holds a "blues" sticker')
    assert.deepEqual(await ids(db, `select id from public.search_packs('dukh office')`), [p.office], 'title words in any order')
    assert.deepEqual(await ids(db, `select id from public.search_packs('salary')`), [p.office], 'a member sticker')
    assert.deepEqual(await ids(db, `select id from public.search_packs('diwali')`), [p.fest, p.mixed], 'title before members')
    assert.deepEqual(await ids(db, `select id from public.search_packs('chai')`), [p.chai, p.nautanki], 'title before members')
    // Filters.
    assert.deepEqual(await ids(db, `select id from public.search_packs('drama', false, null, 'animated')`), [p.dramaAnim])
    assert.deepEqual(await ids(db, `select id from public.search_packs('drama', false, 'office')`), [p.office])
    assert.deepEqual(await ids(db, `select id from public.search_packs('drama', false, 'OFFICE', 'animated')`), [])
    assert.deepEqual(sorted(await ids(db, `select id from public.search_packs('drama', true, 'funny', 'static')`)), sorted([p.drama, p.adult]))
    // One typo.
    assert.deepEqual(await ids(db, `select id from public.search_packs('drma')`), [p.drama, p.dramaAnim, p.office])
    assert.deepEqual(await ids(db, `select id from public.search_packs('ofice')`), [p.office])
    // The result is a discover_packs row; named parameters resolve.
    const [row] = await both(db, `select * from public.search_packs(q => 'chai', include_adult => false,
      p_category => null, p_kind => null, max_rows => 5)`)
    const [view] = await asAnon(db, 'select * from public.discover_packs where id = $1', [p.chai])
    assert.deepEqual(row, view)
    assert.equal(row.cover_path, null)
    assert.equal(row.sticker_count, 3)
  })

  test('search_packs never serves adult packs to a general caller, nor finds a pack through a wrong-rated member', async () => {
    assert.deepEqual(await ids(db, `select id from public.search_packs('spicy')`), [])
    assert.deepEqual(await ids(db, `select id from public.search_packs('raat')`), [])
    assert.deepEqual(await ids(db, `select id from public.search_packs('raat', null)`), [])
    assert.deepEqual(await ids(db, `select id from public.search_packs('raat', true)`), [p.adult])
    // "Mixed Bag" is general and holds an adult "spicy" sticker: that sticker must not surface the pack.
    assert.deepEqual(await ids(db, `select id from public.search_packs('spicy', true)`), [p.adult])
  })

  test('words that only unpublished stickers or packs carry find nothing, even inside a published pack', async () => {
    // "Drama queen hidden" sits in Drama Queens, the draft / held / rejected / taken-down ones in Big Pack, and the
    // unpublished packs are titled "Drama Queens <status>".
    for (const word of ['draft', 'held', 'hidden', 'rejected', 'taken_down', 'archived']) {
      assert.deepEqual(await both(db, 'select id from public.search_stickers_v2($1, true)', [word]), [], `stickers: ${word}`)
      assert.deepEqual(await both(db, 'select id from public.search_packs($1, true)', [word]), [], `packs: ${word}`)
    }
  })

  test('related_packs: same series, then same category, then shared tags; never itself, never unpublished', async () => {
    const related = await ids(db, 'select id from public.related_packs($1)', [p.drama])
    assert.deepEqual(related, [p.dramaAnim, p.nautanki, p.chai, p.office],
      'the moving twin and volume 2 (series; the twin also shares the category), a funny pack (category), the office pack (only shares the tag "drama")')
    assert.deepEqual(await ids(db, 'select id from public.related_packs($1)', [p.drama]), related, 'deterministic')
    assert.deepEqual(await ids(db, 'select id from public.related_packs($1, true)', [p.drama]),
      [p.dramaAnim, p.adult, p.nautanki, p.chai, p.office], 'the 18+ pack of the series appears only when asked for; more shared tags win a tie')
    assert.deepEqual(await ids(db, 'select id from public.related_packs(p_pack => $1, include_adult => false, max_rows => 1)', [p.drama]), [p.dramaAnim])
    assert.equal((await ids(db, 'select id from public.related_packs($1, false, 0)', [p.drama])).length, 1)
    assert.equal((await ids(db, 'select id from public.related_packs($1, false, 100000)', [p.drama])).length, 4)
    assert.equal((await ids(db, 'select id from public.related_packs($1, false, null)', [p.drama])).length, 4)
    // Shared tags alone relate packs of different categories, both ways.
    assert.deepEqual(sorted(await ids(db, 'select id from public.related_packs($1)', [p.office])), sorted([p.drama, p.dramaAnim]))
    assert.deepEqual(await ids(db, 'select id from public.related_packs($1)', [p.fest]), [p.mixed])
    assert.deepEqual(await ids(db, 'select id from public.related_packs($1)', [p.big]), [],
      'nothing alike (its unpublished "drama" stickers do not count): nothing returned')
    const [row] = await both(db, 'select * from public.related_packs($1) limit 1', [p.drama])
    assert.deepEqual(row, (await asAnon(db, 'select * from public.discover_packs where id = $1', [p.dramaAnim]))[0])
  })

  test('related_packs: an adult or unpublished pack is no seed for a general caller', async () => {
    assert.deepEqual(await ids(db, 'select id from public.related_packs($1)', [p.adult]), [])
    assert.deepEqual(await ids(db, 'select id from public.related_packs($1, null)', [p.adult]), [])
    const adultSeed = await ids(db, 'select id from public.related_packs($1, true)', [p.adult])
    assert.deepEqual(sorted(adultSeed.slice(0, 2)), sorted([p.drama, p.dramaAnim]), 'the general packs of its series')
    assert.ok(!adultSeed.includes(p.adult))
    for (const id of [...Object.values(p.unpublished), NOBODY, null]) {
      assert.deepEqual(await both(db, 'select id from public.related_packs($1, true)', [id]), [])
    }
  })

  test('related_stickers: shared tags, then category, then same source or pack; never itself', async () => {
    const related = await ids(db, 'select id from public.related_stickers($1)', [s.dq1])
    assert.deepEqual(related, [s.dq3, s.dq2, s.dqAnim, s.offDrama, s.funnyPlain, s.sameSource],
      '2 tags; 1 tag + category + same pack; 1 tag + category; 1 tag; category only; same source only')
    assert.deepEqual(await ids(db, 'select id from public.related_stickers($1)', [s.dq1]), related, 'deterministic')
    assert.deepEqual(await ids(db, 'select id from public.related_stickers($1, true)', [s.dq1]),
      [s.dq3, s.dq2, s.adult[2], s.adult[1], s.adult[0], s.dqAnim, s.offDrama, s.funnyPlain, s.sameSource])
    assert.deepEqual(await ids(db, 'select id from public.related_stickers(p_sticker => $1, include_adult => false, max_rows => 2)', [s.dq1]), [s.dq3, s.dq2])
    assert.equal((await ids(db, 'select id from public.related_stickers($1, false, 0)', [s.dq1])).length, 1)
    assert.equal((await ids(db, 'select id from public.related_stickers($1, false, 100000)', [s.dq1])).length, 6)
    assert.equal((await ids(db, 'select id from public.related_stickers($1, false, null)', [s.dq1])).length, 6)
    const [row] = await both(db, 'select * from public.related_stickers($1) limit 1', [s.dq1])
    assert.deepEqual(row, (await asAnon(db, 'select * from public.discover_stickers where id = $1', [s.dq3]))[0])
  })

  test('related_stickers: an adult or unpublished sticker is no seed for a general caller', async () => {
    assert.deepEqual(await ids(db, 'select id from public.related_stickers($1)', [s.adult[0]]), [])
    assert.deepEqual(await ids(db, 'select id from public.related_stickers($1, null)', [s.adult[0]]), [])
    const adultSeed = await ids(db, 'select id from public.related_stickers($1, true)', [s.adult[0]])
    assert.deepEqual(sorted(adultSeed.slice(0, 2)), sorted([s.adult[1], s.adult[2]]), 'its pack mates share both tags')
    assert.ok(adultSeed.includes(s.dq1) && !adultSeed.includes(s.adult[0]))
    // "Mixed Bag" (general) wrongly holds an adult sticker: that makes it nobody's pack mate, whoever asks.
    const otherDiwali = sorted([s.fest[1], s.fest[2]])
    assert.deepEqual(sorted(await ids(db, 'select id from public.related_stickers($1)', [s.fest[0]])), otherDiwali)
    assert.deepEqual(sorted(await ids(db, 'select id from public.related_stickers($1, true)', [s.fest[0]])), otherDiwali)
    assert.ok(!adultSeed.some((id) => s.fest.includes(id)))
    for (const id of [...Object.values(s.unpublished), NOBODY, null]) {
      assert.deepEqual(await both(db, 'select id from public.related_stickers($1, true)', [id]), [])
    }
  })

  test('pack_previews: first stickers of each pack in pack order, published ones of the pack rating only', async () => {
    const previews = (packs, ...rest) => both(db,
      `select * from public.pack_previews($1::uuid[]${rest.map((_, i) => `, $${i + 2}`).join('')})`, [packs, ...rest])
    const row = (packId, stickerId, position) => ({ pack_id: packId, file_path: path[stickerId], position })

    assert.deepEqual(await previews([p.office]),
      [row(p.office, s.offDrama, 0), row(p.office, s.off2, 1), row(p.office, s.off3, 2), row(p.office, s.off1, 3)], 'by position, not insert order')
    assert.deepEqual(await previews([p.drama]), [row(p.drama, s.dq1, 0), row(p.drama, s.dq2, 2), row(p.drama, s.dq3, 3)],
      'the hidden sticker at position 1 is skipped')
    assert.deepEqual(await previews([p.office, p.drama, p.office], 2),
      [row(p.office, s.offDrama, 0), row(p.office, s.off2, 1), row(p.drama, s.dq1, 0), row(p.drama, s.dq2, 2)],
      'in the order asked for, a repeated id once')
    // per_pack is clamped to 1..8, default 5.
    assert.equal((await previews([p.big])).length, 5)
    assert.equal((await previews([p.big], 0)).length, 1)
    assert.equal((await previews([p.big], -3)).length, 1)
    assert.equal((await previews([p.big], 99)).length, 8)
    assert.equal((await previews([p.big], null)).length, 5)
    assert.deepEqual((await previews([p.big], 8)).map((r) => r.position), [0, 1, 2, 3, 4, 5, 6, 7])
    // Only the first 60 ids are looked at.
    const padding = Array.from({ length: 60 }, (_, i) => `00000000-0000-4000-8000-${i.toString(16).padStart(12, '0')}`)
    assert.deepEqual(await previews([...padding, p.drama]), [])
    assert.equal((await previews([...padding.slice(1), p.drama])).length, 3)
    assert.deepEqual(await previews([]), [])
    assert.deepEqual(await previews(null), [])
    assert.deepEqual(await previews([NOBODY]), [])
    // Like discover_pack_stickers, a published pack below the 3-sticker Discover minimum still answers.
    assert.equal((await previews([p.small])).length, 2)
    // Named parameters as PostgREST sends them.
    const named = await both(db, 'select * from public.pack_previews(p_packs => $1::uuid[], per_pack => 1)', [[p.chai]])
    assert.deepEqual(named, [row(p.chai, s.chai[0], 0)])
    assert.deepEqual(Object.keys(named[0]), ['pack_id', 'file_path', 'position'])
  })

  test('pack_previews never hands adult stickers to a general caller, and no unpublished pack answers', async () => {
    const previews = (packs, ...rest) => both(db,
      `select * from public.pack_previews($1::uuid[]${rest.map((_, i) => `, $${i + 2}`).join('')})`, [packs, ...rest])
    assert.deepEqual(await previews([p.adult]), [], 'an adult pack id is not enough')
    assert.deepEqual(await previews([p.adult], 5, false), [])
    assert.deepEqual(await previews([p.adult], 5, null), [])
    assert.deepEqual((await previews([p.adult], 5, true)).map((r) => r.file_path), s.adult.map((id) => path[id]))
    assert.deepEqual((await previews([p.adult, p.chai])).map((r) => r.pack_id), [p.chai, p.chai, p.chai])
    // The adult sticker wrongly placed first in a general pack is skipped, whoever asks.
    const mixed = s.fest.map((id) => path[id])
    assert.deepEqual((await previews([p.mixed])).map((r) => r.file_path), mixed)
    assert.deepEqual((await previews([p.mixed], 5, true)).map((r) => r.file_path), mixed)
    assert.deepEqual(await previews(Object.values(p.unpublished), 8, true), [])
    // The existing pack function serves the same stickers in the same order.
    for (const id of [p.office, p.drama, p.mixed]) {
      const full = (await asAnon(db, 'select file_path from public.discover_pack_stickers($1)', [id])).map((r) => r.file_path)
      assert.deepEqual((await previews([id], 8)).map((r) => r.file_path), full.slice(0, 8))
    }
  })

  test('a sticker or pack that gets hidden leaves every function at once (and comes back when restored)', async () => {
    await db.query(`update public.stickers set status = 'hidden' where id = $1`, [s.dq3])
    await db.query(`update public.packs set status = 'hidden' where id = $1`, [p.dramaAnim])
    try {
      assert.ok(!(await ids(db, `select id from public.search_stickers_v2('drama', true)`)).includes(s.dq3))
      assert.ok(!(await ids(db, `select id from public.search_stickers_v2('drma', true)`)).includes(s.dq3))
      assert.ok(!(await ids(db, 'select id from public.related_stickers($1, true)', [s.dq1])).includes(s.dq3))
      assert.deepEqual(await both(db, 'select id from public.related_stickers($1, true)', [s.dq3]), [])
      // "Drama Queens" drops to two published stickers, below the Discover minimum, and its twin is hidden.
      assert.deepEqual(await ids(db, `select id from public.search_packs('drama', true)`), [p.adult, p.office])
      assert.deepEqual(await ids(db, 'select id from public.related_packs($1, true)', [p.adult]), [p.nautanki, p.chai, p.office])
      assert.deepEqual(await both(db, 'select id from public.related_packs($1, true)', [p.dramaAnim]), [])
      assert.deepEqual(await both(db, 'select * from public.pack_previews($1::uuid[])', [[p.dramaAnim]]), [])
      assert.deepEqual((await both(db, 'select * from public.pack_previews($1::uuid[])', [[p.drama]])).map((r) => r.position), [0, 2])
    } finally {
      await db.query(`update public.stickers set status = 'published' where id = $1`, [s.dq3])
      await db.query(`update public.packs set status = 'published' where id = $1`, [p.dramaAnim])
    }
    assert.deepEqual(await ids(db, 'select id from public.related_packs($1)', [p.drama]), [p.dramaAnim, p.nautanki, p.chai, p.office])
    assert.deepEqual(sorted(await ids(db, `select id from public.search_stickers_v2('drama')`)), dramaGeneral())
  })

  test('the five functions are read-only, read the tables themselves, and the anonymous key may call them', async () => {
    const { rows } = await db.query(`
      select p.proname, p.provolatile, p.prosecdef, l.lanname, p.proconfig,
             has_function_privilege('anon', p.oid, 'execute') as anon,
             has_function_privilege('authenticated', p.oid, 'execute') as authenticated,
             pg_get_function_identity_arguments(p.oid) as args
      from pg_proc p join pg_language l on l.oid = p.prolang
      where p.pronamespace = 'public'::regnamespace
        and p.proname in ('search_stickers_v2', 'search_packs', 'related_packs', 'related_stickers', 'pack_previews')
      order by p.proname`)
    assert.deepEqual(rows.map((r) => [r.proname, r.args]), [
      ['pack_previews', 'p_packs uuid[], per_pack integer, include_adult boolean'],
      ['related_packs', 'p_pack uuid, include_adult boolean, max_rows integer'],
      ['related_stickers', 'p_sticker uuid, include_adult boolean, max_rows integer'],
      ['search_packs', 'q text, include_adult boolean, p_category text, p_kind text, max_rows integer'],
      ['search_stickers_v2', 'q text, include_adult boolean, p_category text, p_kind text, max_rows integer, p_offset integer'],
    ], 'one overload each, with the agreed parameter names')
    for (const r of rows) {
      assert.equal(r.provolatile, 's', `${r.proname} is stable`)
      assert.equal(r.prosecdef, true, `${r.proname} runs as its owner: phones cannot read the tables (20261225000002)`)
      assert.equal(r.lanname, 'sql')
      assert.ok(r.proconfig.includes('search_path=public, pg_temp'), `${r.proname}: ${r.proconfig}`)
      assert.ok(r.anon && r.authenticated, `${r.proname} is callable with the phones' keys`)
    }
    // The pinned typo threshold stays inside the function.
    await both(db, `select id from public.search_stickers_v2('drma')`)
    assert.equal((await db.query(`select current_setting('pg_trgm.strict_word_similarity_threshold') as t`)).rows[0].t, '0.5')
  })
})

test('row limits and the offset are clamped (max_rows 1..200, offset 0..2000)', async () => {
  const db = await project()
  // 2100 published stickers that all match "bulkword"; 205 packs of three of them each.
  await db.exec(`
    insert into public.stickers (recipe, kind, file_path, sha256, bytes, status, caption, category, tags, published_at)
    select 'caption', 'static', 'bulk/' || g || '.webp', 'b' || lpad(to_hex(g), 63, '0'), 1000, 'published',
           'bulkword ' || g, 'bulk', array['bulktag'], timestamptz '2026-12-01' - g * interval '1 second'
    from generate_series(1, 2100) g;
    insert into public.packs (title, kind, category, status)
    select 'Bulkpack ' || g, 'static', 'bulk', 'published' from generate_series(1, 205) g;
    insert into public.pack_items (pack_id, sticker_id, position)
    select p.id, s.id, row_number() over (partition by p.id order by s.published_at desc)
    from public.packs p cross join (select id, published_at from public.stickers order by published_at desc limit 3) s;`)
  const count = async (sql, params = []) => (await asAnon(db, `select count(*)::int as n from ${sql}`, params))[0].n
  const { rows: [first] } = await db.query(`select id from public.stickers order by published_at desc limit 1`)
  const { rows: [firstPack] } = await db.query(`select id from public.packs order by title limit 1`)

  assert.equal(await count(`public.search_stickers_v2('bulkword')`), 60, 'default page')
  assert.equal(await count(`public.search_stickers_v2('bulkword', false, null, null, 100000)`), 200)
  assert.equal(await count(`public.search_stickers_v2('bulkword', false, null, null, 200, 2000)`), 100)
  assert.equal(await count(`public.search_stickers_v2('bulkword', false, null, null, 200, 900000)`), 100, 'offset stops at 2000')
  const head = await asAnon(db, `select id from public.search_stickers_v2('bulkword', false, null, null, 5, 0)`)
  assert.deepEqual(await asAnon(db, `select id from public.search_stickers_v2('bulkword', false, null, null, 5, -40)`), head)
  assert.equal(head.length, 5)

  assert.equal(await count(`public.search_packs('bulkpack')`), 40, 'default page')
  assert.equal(await count(`public.search_packs('bulkpack', false, null, null, 100000)`), 200)
  assert.equal(await count(`public.search_packs('bulkword', false, null, null, 100000)`), 200, 'through member stickers')
  assert.equal(await count(`public.related_packs($1)`, [firstPack.id]), 12, 'default')
  assert.equal(await count(`public.related_packs($1, false, 100000)`, [firstPack.id]), 200)
  assert.equal(await count(`public.related_stickers($1)`, [first.id]), 24, 'default')
  assert.equal(await count(`public.related_stickers($1, false, 100000)`, [first.id]), 200)
  await db.close()
})

test('the discover migration applies twice without error and keeps working', async () => {
  const db = await project()
  const sql = readFileSync(join(migrations, MIGRATION), 'utf8')
  await db.exec(sql)
  await db.exec(sql)
  // Replacing a function gives it the caller's rights again, so the file that closed the tables has to follow.
  await db.exec(readFileSync(join(migrations, '20261225000002_catalogue_only.sql'), 'utf8'))
  const { rows: indexes } = await db.query(
    `select indexname from pg_indexes where schemaname = 'public' and indexname in ('packs_title_trgm', 'stickers_tags') order by 1`)
  assert.deepEqual(indexes.map((r) => r.indexname), ['packs_title_trgm', 'stickers_tags'])
  const { rows: [fns] } = await db.query(`select count(*)::int as n from pg_proc where pronamespace = 'public'::regnamespace
    and proname in ('search_stickers_v2', 'search_packs', 'related_packs', 'related_stickers', 'pack_previews')`)
  assert.equal(fns.n, 5, 'no duplicate overloads')
  const id = await sticker(db, 'Chai pe charcha', ['chai'])
  assert.deepEqual(await asAnon(db, `select id from public.search_stickers_v2('chai')`), [{ id }])
  // The old search and pack functions are untouched.
  assert.deepEqual(await asAnon(db, `select id from public.search_stickers('chai', false, 60)`), [{ id }])
  await db.close()
})
