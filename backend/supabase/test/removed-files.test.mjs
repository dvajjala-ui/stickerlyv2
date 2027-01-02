// What is taken down goes away everywhere (20261231000003): other stickers of the same picture, a pack's small picture, and
// the files of stickers whose rows are deleted.
import assert from 'node:assert/strict'
import { after, before, beforeEach, describe, test } from 'node:test'
import { project } from './project.mjs'

const ADMIN = '00000000-0000-4000-8000-0000000000ad'
const PHONE = '00000000-0000-4000-8000-0000000000f1'

describe('nothing of a removed sticker stays', () => {
  let db
  let n = 0
  const rows = async (sql, params = []) => (await db.query(sql, params)).rows
  const one = async (sql, params = []) => (await rows(sql, params))[0]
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
    const row = { recipe: 'caption', kind: 'static', file_path: `r/${n}.webp`, sha256: n.toString(16).padStart(64, '0'), bytes: 1000, status: 'published', ...extra }
    const c = Object.keys(row)
    const made = await one(`insert into public.stickers (${c.join(', ')}) values (${c.map((_, i) => `$${i + 1}`).join(', ')}) returning id, file_path`, Object.values(row))
    await store(made.file_path.startsWith('clip-review/') ? 'sources' : 'stickers', made.file_path)
    return made
  }
  const store = (bucket, name) => db.query('insert into storage.objects (bucket_id, name) values ($1, $2)', [bucket, name])
  async function pack(stickers) {
    const { id } = await one("insert into public.packs (title, kind, status, cover_sticker_id) values ('Chai Time', 'static', 'published', $1) returning id", [stickers[0].id])
    for (const [i, s] of stickers.entries()) await db.query('insert into public.pack_items (pack_id, sticker_id, position) values ($1, $2, $3)', [id, s.id, i])
    await store('stickers', `trays/${id}.png`)
    return { id, tray: `trays/${id}.png` }
  }
  const takeDown = (type, id) => as(ADMIN, "select public.take_down($1, $2, 'person')", [type, id])
  const listed = async () => (await as(ADMIN, 'select bucket, name from public.taken_down_files()')).map((f) => `${f.bucket}/${f.name}`)
  const state = async (id) => one('select status, hidden_reason from public.stickers where id = $1', [id])

  before(async () => {
    db = await project()
    await db.query('insert into auth.users (id) values ($1), ($2)', [ADMIN, PHONE])
    await db.query("insert into public.admins (user_id, email) values ($1, 'mod@example.test')", [ADMIN])
  })
  after(() => db.close())
  beforeEach(() => db.exec('truncate public.stickers, public.packs, public.takedowns, public.source_images cascade; delete from storage.objects'))

  test('another sticker made from the same picture is hidden, for an admin to decide; other pictures stay', async () => {
    const source = async (sha) => (await one(`insert into public.source_images (sha256, storage_path, mime, bytes, site, status)
      values (repeat($1, 64), 's/' || $1 || '.webp', 'image/webp', 10, 'reddit', 'used') returning id`, [sha])).id
    const [picture, other] = [await source('a'), await source('b')]
    const [gone, twin, draft] = [await sticker({ source_id: picture }), await sticker({ source_id: picture }), await sticker({ source_id: picture, status: 'draft' })]
    const [elsewhere, drawn] = [await sticker({ source_id: other }), await sticker()]
    await takeDown('sticker', gone.id)
    assert.equal((await state(gone.id)).status, 'taken_down')
    assert.deepEqual(await state(twin.id), { status: 'hidden', hidden_reason: 'safety:taken_down' })
    assert.equal((await state(draft.id)).status, 'draft')
    for (const s of [elsewhere, drawn]) assert.deepEqual(await state(s.id), { status: 'published', hidden_reason: null })
    assert.deepEqual(await listed(), [`stickers/${gone.file_path}`], 'a hidden sticker keeps its file')
  })

  test("a pack's small picture goes with its cover, and with the pack", async () => {
    const four = [await sticker(), await sticker(), await sticker(), await sticker()]
    const p = await pack(four)
    await takeDown('sticker', four[1].id)
    assert.deepEqual(await listed(), [`stickers/${four[1].file_path}`], 'the cover is another sticker')
    await takeDown('sticker', four[0].id)
    assert.deepEqual((await listed()).sort(), [`stickers/${four[0].file_path}`, `stickers/${four[1].file_path}`, `stickers/${p.tray}`])
    const q = await pack([await sticker(), await sticker(), await sticker()])
    await db.query("delete from storage.objects where name not like 'trays/%'")
    await takeDown('pack', q.id)
    assert.deepEqual((await listed()).sort(), [`stickers/${p.tray}`, `stickers/${q.tray}`].sort())
    await db.query('delete from public.packs where id = $1', [q.id])
    assert.deepEqual((await listed()).sort(), [`stickers/${p.tray}`, `stickers/${q.tray}`].sort(), 'also when its row is gone')
  })

  test('the files of deleted stickers can be found and deleted by an admin, and by nobody else', async () => {
    await db.query("insert into storage.objects (bucket_id, name) values ('sounds', 'r/own.ogg'), ('sounds', 'r/shared.ogg')")
    const sound = (path) => ({ sound_path: path, sound_sha256: 'a'.repeat(64), sound_ms: 900, sound_format: 'opus' })
    const [own, shared, stays] = [await sticker(sound('r/own.ogg')), await sticker(sound('r/shared.ogg')), await sticker(sound('r/shared.ogg'))]
    const clip = await sticker({ kind: 'animated', status: 'draft', file_path: 'clip-review/1.webp' })
    assert.deepEqual(await listed(), [])
    await as(ADMIN, 'delete from public.stickers where id = any($1)', [[own.id, shared.id, clip.id]])
    const expected = ['sounds/r/own.ogg', 'sources/clip-review/1.webp', `stickers/${own.file_path}`, `stickers/${shared.file_path}`]
    assert.deepEqual((await listed()).sort(), [...expected].sort())
    assert.deepEqual(await as(PHONE, 'delete from storage.objects returning name'), [])
    await assert.rejects(as(PHONE, 'select * from public.removed_files'), /permission denied/)
    // Start fresh deletes the rows first and then exactly these files.
    const deleted = await as(ADMIN, "delete from storage.objects where bucket_id in ('stickers', 'sources') returning bucket_id || '/' || name as file")
    assert.deepEqual(deleted.map((r) => r.file).sort(), expected.slice(1).sort())
    assert.ok((await rows('select name from storage.objects')).some((f) => f.name === stays.file_path))

    // The same path used again belongs to the new sticker.
    await sticker({ file_path: own.file_path })
    assert.ok(!(await listed()).includes(`stickers/${own.file_path}`))
  })
})
