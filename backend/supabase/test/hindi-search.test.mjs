// Search in Hindi letters (20261225000003): the two searches also look for the Hinglish spelling of Devanagari words.
// A search without Devanagari must answer exactly as before: the functions of 20261208000001 run beside the new ones.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { after, before, describe, test } from 'node:test'
import { asAnon, migrations, project } from './project.mjs'

const sql = (name) => readFileSync(join(migrations, name), 'utf8')
const NEW = '20261225000003_hindi_search.sql'

let n = 0
async function add(db, table, row) {
  const columns = Object.keys(row)
  const { rows } = await db.query(
    `insert into public.${table} (${columns.join(', ')}) values (${columns.map((_, i) => `$${i + 1}`).join(', ')}) returning id`,
    Object.values(row))
  return rows[0].id
}
const sticker = (db, caption, tags = [], extra = {}) => {
  n += 1
  return add(db, 'stickers', {
    recipe: 'caption', kind: 'static', rating: 'general', category: 'funny', status: 'published', caption, tags, bytes: 1000,
    file_path: `hindi/${n}.webp`, sha256: n.toString(16).padStart(64, '0'),
    published_at: new Date(Date.UTC(2026, 11, 1, 0, n)).toISOString(), ...extra })
}
async function pack(db, title, stickers) {
  const id = await add(db, 'packs', { title, kind: 'static', rating: 'general', category: 'funny', status: 'published' })
  for (const [position, sticker_id] of stickers.entries()) {
    await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [id, sticker_id, position])
  }
  return id
}

describe('search in Hindi letters', () => {
  let db
  const s = {}
  const p = {}
  const stickers = async (q, adult = false) =>
    (await asAnon(db, 'select id from public.search_stickers_v2($1, $2)', [q, adult])).map((r) => r.id)
  const packs = async (q, adult = false) => (await asAnon(db, 'select id from public.search_packs($1, $2)', [q, adult])).map((r) => r.id)
  const latin = async (q) => (await db.query('select public.search_latin($1) as l', [q])).rows[0].l

  before(async () => {
    db = await project()
    s.love = await sticker(db, 'koi mujhse pyaar kyun karega', ['pyaar', 'love'])
    s.angry = await sticker(db, 'Dekh raha hai Binod', ['gussa', 'angry'])
    s.hindi = await sticker(db, 'बहुत हो गई पढ़ाई', ['exam'])
    s.study = await sticker(db, 'Kyu nahi hori padhai', ['padhai', 'school'])
    s.morning = await sticker(db, 'Chai first, problems later', ['good morning', 'chai'])
    s.office = await sticker(db, 'Boss aa gaya', ['office', 'monday'])
    s.adult = await sticker(db, 'pyaar wala joke', ['pyaar'], { rating: 'adult' })
    s.hidden = await sticker(db, 'purana pyaar', ['pyaar'], { status: 'hidden' })
    p.love = await pack(db, 'Pyaar Aur Lafde', [s.love, s.angry, s.office])
    p.mixed = await pack(db, 'Roz Ka Drama', [s.study, s.hindi, s.morning])
  })
  after(() => db.close())

  test('words are spelled the way stickers are described', async () => {
    const spelled = [
      ['प्यार', 'pyaar'], ['गुस्सा', 'gussa'], ['हँसी', 'hansi'], ['चाय', 'chai'], ['शादी', 'shaadi'], ['बिल्ली', 'billi'], ['नींद', 'neend'],
      ['रोना', 'rona'], ['भाई', 'bhai'], ['इतना', 'itna'], ['करना', 'karna'], ['मतलब', 'matlab'], ['समझा', 'samjha'], ['नमस्ते', 'namaste'],
      ['अच्छा', 'achha'], ['बच्चा', 'baccha'], ['मित्र', 'mitra'], ['खाना', 'khana'], ['पापा', 'papa'], ['होली', 'holi'], ['विवाह', 'vivah'],
      ['ज्ञान', 'gyaan'], ['ज़िंदगी', 'zindagi'], ['संबंध', 'sambandh'], ['हूँ', 'hoon'], ['नहीं', 'nahi'], ['यहीं', 'yahi'], ['ज़मीन', 'zameen'],
      ['मॉर्निंग', 'morning'], ['क्रिकेट', 'cricket'], ['गुड मॉर्निंग, bhai! १२', 'good morning, bhai! 12'], ['only latin %_', 'only latin %_'],
    ]
    for (const [word, expected] of spelled) assert.equal(await latin(word), expected, word)
    // a letter with a dot below, as two signs and as one
    assert.equal(await latin('\u0922\u093c'), await latin('\u095d'))
    assert.equal(await latin('\u092e\u093e\u095e'), 'maaf')
    // signs that stand alone are no reason to fail
    for (const odd of ['\u094d', '\u0902', '\u093c', '\u093e', '\u0950', '\u0964', '\u0915\u094d', '\u094d\u093e\u093c\u0902', '']) {
      assert.equal(typeof await latin(odd), 'string', JSON.stringify(odd))
    }
  })

  test('a search in Hindi letters finds what its Hinglish spelling finds', async () => {
    for (const [hindi, hinglish] of [['प्यार', 'pyaar'], ['गुस्सा', 'gussa'], ['गुड मॉर्निंग', 'good morning'], ['ऑफिस', 'office'], ['चाय', 'chai']]) {
      const found = await stickers(hindi)
      assert.ok(found.length, hindi)
      assert.deepEqual(found, await stickers(hinglish), hindi)
      assert.deepEqual(await packs(hindi), await packs(hinglish), hindi)
    }
    assert.deepEqual(await packs('प्यार'), [p.love])
  })

  test('a sticker written in Hindi letters is still found, once, beside the Hinglish ones', async () => {
    assert.deepEqual((await stickers('पढ़ाई')).sort(), [s.hindi, s.study].sort())
    assert.deepEqual(await packs('पढ़ाई'), [p.mixed])
  })

  test('18+ and hidden stickers stay out', async () => {
    assert.deepEqual(await stickers('प्यार'), [s.love])
    assert.deepEqual((await stickers('प्यार', true)).sort(), [s.love, s.adult].sort())
  })

  test('without Hindi letters every answer and its order are what they were', async () => {
    const before = sql('20261208000001_discover_search_related.sql')
    for (const name of ['search_stickers_v2', 'search_packs']) {
      const start = before.indexOf(`create or replace function public.${name}`)
      await db.exec(before.slice(start, before.indexOf('$$;', start) + 3).replace(`public.${name}`, `public.old_${name}`))
    }
    let found = 0
    const searches = ['pyaar', 'gussa', 'good morning', 'ofice', 'padhi', 'chai', 'a', 'o', 'boss', 'drama', '%', '_', '%a_', '\\', ' ', '', null,
      'zzzz', 'x'.repeat(81)]
    for (const q of searches) {
      for (const adult of [false, true, null]) {
        for (const name of ['search_stickers_v2', 'search_packs']) {
          const ask = async (f) => (await db.query(`select id from public.${f}($1, $2)`, [q, adult])).rows.map((r) => r.id)
          const now = await ask(name)
          assert.deepEqual(now, await ask(`old_${name}`), `${name}(${q}, ${adult})`)
          found += now.length
        }
      }
    }
    assert.ok(found > 50, `the comparison saw ${found} rows`)
  })

  test('phones may call the searches, not what is behind them', async () => {
    for (const call of ["public.search_latin('x')", "public.search_terms('x')"]) {
      await assert.rejects(asAnon(db, `select ${call}`), /permission denied/)
    }
    const { rows } = await db.query(`select proname, prosecdef, provolatile from pg_proc
      where proname in ('search_stickers_v2', 'search_packs') order by 1`)
    assert.deepEqual(rows, [{ proname: 'search_packs', prosecdef: true, provolatile: 's' },
      { proname: 'search_stickers_v2', prosecdef: true, provolatile: 's' }])
  })

  test('the migration can run twice', async () => {
    await db.exec(sql(NEW))
    assert.deepEqual(await stickers('प्यार'), [s.love])
  })
})
