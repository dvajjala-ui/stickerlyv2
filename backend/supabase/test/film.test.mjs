// Film metadata (20261224000005): additive columns, the search text, the two public views, the worker-only Wikidata
// answers and the switches. Read as the phones' anonymous key would.
import assert from 'node:assert/strict'
import { after, before, describe, test } from 'node:test'
import { asAnon, project } from './project.mjs'

const MIGRATION = '20261224000005_film_metadata.sql'
const HASH = (n) => n.toString(16).padStart(64, '0')
const view = async (db, name) => (await db.query(
  `select column_name from information_schema.columns where table_schema = 'public' and table_name = $1
   order by ordinal_position`, [name])).rows.map((r) => r.column_name)

let n = 0
async function sticker(db, extra = {}) {
  n += 1
  const row = { recipe: 'caption', kind: 'static', category: 'movies', caption: `Line ${n}`, status: 'published',
    file_path: `film/${n}.webp`, sha256: HASH(n), bytes: 1000, ...extra }
  const columns = Object.keys(row)
  const { rows } = await db.query(
    `insert into public.stickers (${columns.join(', ')}) values (${columns.map((_, i) => `$${i + 1}`).join(', ')})
     returning id`, Object.values(row))
  return rows[0].id
}

describe('film metadata', () => {
  let db
  let old
  const before5 = {}
  before(async () => {
    db = await project({ name: MIGRATION, seed: async (db) => {
      old = await sticker(db, { caption: 'Made before' })
      before5.stickers = await view(db, 'discover_stickers')
      before5.packs = await view(db, 'discover_packs')
      before5.row = (await db.query('select * from public.stickers where id = $1', [old])).rows[0]
    } })
  })
  after(() => db.close())

  test('a sticker made before keeps every value and gets empty new ones', async () => {
    const row = (await db.query('select * from public.stickers where id = $1', [old])).rows[0]
    for (const [key, value] of Object.entries(before5.row)) assert.deepEqual(row[key], value, key)
    assert.equal(row.film, null)
    assert.equal(row.details_at, null)
  })

  test('the public views only gain columns at the end', async () => {
    const stickers = await view(db, 'discover_stickers')
    const packs = await view(db, 'discover_packs')
    // This migration's columns come right after the earlier ones, in order (a later migration may add more after them).
    assert.deepEqual(stickers.slice(0, before5.stickers.length), before5.stickers)
    assert.deepEqual(stickers.slice(before5.stickers.length, before5.stickers.length + 6),
      ['film', 'dialogue', 'song', 'occasion', 'reaction', 'situation'])
    assert.deepEqual(packs.slice(0, before5.packs.length), before5.packs)
    assert.deepEqual(packs.slice(before5.packs.length, before5.packs.length + 1), ['film'])
  })

  test('a phone finds a sticker by film, line, reaction and the words on the picture', async () => {
    const id = await sticker(db, { film: 'Hera Pheri', dialogue: 'Yeh Baburao ka style hai', reaction: 'facepalm',
      occasion: 'salary day', situation: 'when a friend asks for money', song: 'Tun Tunak', era: '2000s',
      picture_text: 'Paisa hi paisa hoga', film_confidence: 0.9 })
    for (const q of ['hera pheri', 'baburao', 'facepalm', 'salary day', 'asks for money', 'tunak', 'paisa hoga']) {
      for (const fn of ['search_stickers', 'search_stickers_v2']) {
        const found = await asAnon(db, `select id, film from public.${fn}($1)`, [q])
        assert.ok(found.some((r) => r.id === id && r.film === 'Hera Pheri'), `${fn} ${q}`)
      }
    }
    const held = await sticker(db, { film: 'Hidden Film', status: 'draft' })
    assert.deepEqual(await asAnon(db, 'select id from public.discover_stickers where id = $1', [held]), [])
    // A later change of one field rebuilds the search text.
    await db.query('update public.stickers set film = $1 where id = $2', ['Welcome', id])
    assert.ok((await asAnon(db, `select id from public.search_stickers('welcome')`)).some((r) => r.id === id))
  })

  test('a published film pack shows its film and the pack functions still answer', async () => {
    const { rows: [pack] } = await db.query(`insert into public.packs (title, kind, series, film, status)
      values ('Hera Pheri reactions', 'static', 'film:hera-pheri', 'Hera Pheri', 'published') returning id`)
    for (let i = 0; i < 3; i++) {
      await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)',
        [pack.id, await sticker(db, { film: 'Hera Pheri' }), i])
    }
    assert.deepEqual(await asAnon(db, 'select title, film from public.discover_packs where id = $1', [pack.id]),
      [{ title: 'Hera Pheri reactions', film: 'Hera Pheri' }])
    assert.equal((await asAnon(db, `select id from public.search_packs('hera pheri')`))[0].id, pack.id)
    assert.equal((await asAnon(db, 'select id from public.discover_pack_stickers($1)', [pack.id])).length, 3)
    await asAnon(db, 'select id from public.related_packs($1)', [pack.id])
  })

  test('values are bounded', async () => {
    const bad = { film: 'x'.repeat(61), film_confidence: 1.1, dialogue: 'x'.repeat(101), song: 'x'.repeat(61),
      era: '1994', occasion: '', reaction: 'x'.repeat(41), situation: 'x'.repeat(161), picture_text: 'x'.repeat(241) }
    for (const [key, value] of Object.entries(bad)) {
      await assert.rejects(sticker(db, { [key]: value }), (e) => e.code === '23514', key)
    }
    for (const era of ['1910s', '1990s', '2020s']) await sticker(db, { era })
  })

  test('the admin catalog finds a picture by its film', async () => {
    const { rows: [row] } = await db.query(`insert into public.source_images (sha256, storage_path, mime, bytes, site, analysis)
      values ($1, 'film.webp', 'image/webp', 100, 'local', $2) returning search_text`,
    [HASH(0xabc), JSON.stringify({ metadata: { film: 'Gol Maal', dialogue: 'Kya baat', song: 'Aanewala', era: '1970s',
      reaction: 'laughing' } })])
    for (const word of ['Gol Maal', 'Kya baat', 'Aanewala', '1970s', 'laughing']) assert.ok(row.search_text.includes(word), word)
  })

  test('only the worker reads or writes the kept Wikidata answers', async () => {
    const { rows } = await db.query(`select relrowsecurity as on from pg_class where oid = 'public.title_checks'::regclass`)
    assert.equal(rows[0].on, true)
    for (const role of ['anon', 'authenticated']) {
      for (const right of ['select', 'insert', 'update', 'delete']) {
        const { rows: [r] } = await db.query(`select has_table_privilege($1, 'public.title_checks', $2) as ok`, [role, right])
        assert.equal(r.ok, false, `${role} ${right}`)
      }
    }
    await db.exec('set role service_role')
    try {
      const save = `insert into public.title_checks (kind, name, candidates) values ('film', 'hera pheri', $1)
        on conflict (kind, name) do update set candidates = excluded.candidates`
      await db.query(save, ['[]'])
      await db.query(save, ['[{"id": "Q5732486", "title": "Hera Pheri", "year": 2000}]'])
      assert.equal((await db.query('select candidates from public.title_checks')).rows[0].candidates[0].year, 2000)
      await assert.rejects(db.query(`insert into public.title_checks (kind, name) values ('actor', 'x')`), (e) => e.code === '23514')
    } finally {
      await db.exec('reset role')
    }
  })

  test('the columns switch turns on with the columns, packs and Wikidata stay off, an owner row is kept', async () => {
    const value = async (d) => (await d.query(`select value from public.settings where key = 'film'`)).rows[0].value
    assert.deepEqual(await value(db), { fields: true, wikidata: false, packs: false, min_confidence: 0.8 })
    const mine = { fields: false, packs: false }
    const other = await project({ name: MIGRATION, seed: (d) =>
      d.query(`insert into public.settings (key, value) values ('film', $1)`, [JSON.stringify(mine)]) })
    assert.deepEqual(await value(other), mine)
    await other.close()
  })
})
