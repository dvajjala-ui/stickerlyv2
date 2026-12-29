import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { test } from 'node:test'
import { asAnon, project } from './project.mjs'

test('only admins can create StickerDock channels and choose their public byline at upload', async t => {
  const db = await project()
  t.after(() => db.close())
  const rows = async (sql, params = []) => (await db.query(sql, params)).rows
  const admin = randomUUID()
  const guest = randomUUID()
  await rows('insert into auth.users (id) values ($1), ($2)', [admin, guest])
  await rows('insert into public.admins (user_id, email) values ($1, $2)', [admin, 'editor@example.test'])
  const login = async uid => {
    await db.exec('reset role')
    await rows("select set_config('request.jwt.claim.sub', $1, false)", [uid])
    await db.exec('set role authenticated')
  }
  const create = 'select public.create_editorial_channel($1) as id'
  await assert.rejects(asAnon(db, create, ['Film Reactions']), /permission denied/)
  await login(guest)
  await assert.rejects(rows(create, ['Film Reactions']), /admin required/)
  await assert.rejects(rows('select * from public.list_editorial_channels()'), /admin required/)
  await login(admin)
  const [{ id: film }] = await rows(create, ['Film  Reactions'])
  const [{ id: chai }] = await rows(create, ['Chai'])
  await assert.rejects(rows(create, ['film reactions']), /duplicate/)
  assert.deepEqual(await rows('select * from public.list_editorial_channels()'), [
    { id: chai, name: 'Chai' }, { id: film, name: 'Film Reactions' },
  ])
  const files = [1, 2, 3].map(n => ({ sha256: String(n).padStart(64, '0'), bytes: 1000, label: `film-${n}` }))
  const register = channel => rows(`select * from public.create_channel_owner_pack(
    $1, 'Film Pack', 1, 'static', 'general', 'films', null, false, $2::jsonb)`, [channel, JSON.stringify(files)])
  await assert.rejects(register(randomUUID()), /channel not found/)
  const reserved = await register(film)
  assert.deepEqual(reserved.map(row => row.item_sha256).sort(), files.map(file => file.sha256))
  const [{ packs }] = await rows("select public.list_owner_packs() -> 'packs' as packs")
  assert.deepEqual(packs.map(pack => pack.editorial_channel_id), [film])
  await db.exec('reset role')
  const [{ id: sticker }] = await rows(`insert into public.stickers (recipe, kind, bytes, file_path, sha256, status, credit)
    values ('upload', 'static', 1000, 'editorial-test.webp', $1, 'published', '{"site":"Source"}') returning id`, [files[0].sha256])
  await rows("update public.owner_pack_items set sticker_id = $1, state = 'public' where sha256 = $2",
    [sticker, files[0].sha256])
  await rows("select set_config('request.jwt.claim.sub', '', false)")
  assert.deepEqual(await asAnon(db, 'select * from public.discover_creators'), [{ sticker_id: sticker, pseudonym: 'StickerDock · Film Reactions' }])
  assert.deepEqual(await asAnon(db, 'select credit from public.discover_stickers where id = $1', [sticker]),
    [{ credit: { site: 'Source', editorial_channel: 'StickerDock · Film Reactions' } }])
  await assert.rejects(asAnon(db, 'select * from public.editorial_channels'), /permission denied/)
  await rows("update public.stickers set status = 'hidden' where id = $1", [sticker])
  assert.deepEqual(await asAnon(db, 'select * from public.discover_creators'), [])
})
