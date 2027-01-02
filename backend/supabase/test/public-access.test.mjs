// What the database hands out is what contracts/ says, and nothing else. A new column, table or function that phones
// could reach fails here until a contract names it.
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { after, before, describe, test } from 'node:test'
import { asAnon, project } from './project.mjs'

const contract = (name) => JSON.parse(readFileSync(new URL(`../../../contracts/${name}.json`, import.meta.url), 'utf8'))
const catalogue = contract('catalogue')
const sample = contract('catalogue.sample')
const account = contract('account')
const admin = contract('admin-actions')
const PHONE = '00000000-0000-4000-8000-00000000f001'
const ADMIN = '00000000-0000-4000-8000-00000000ad01'
const HIDDEN = '00000000-0000-4000-8000-0000000000dd'
const VIEWS = Object.keys(catalogue.views)

describe('the public catalogue and the tables behind it', () => {
  let db
  // Signed in: a phone that syncs, or an admin. Postgres sees the same role for both.
  const as = async (uid, sql, params = []) => {
    await db.exec('set role authenticated')
    await db.query(`select set_config('request.jwt.claim.sub', $1, false)`, [uid])
    try {
      return (await db.query(sql, params)).rows
    } finally {
      await db.query(`select set_config('request.jwt.claim.sub', '', false)`)
      await db.exec('reset role')
    }
  }
  const readers = { 'the public key': (...a) => asAnon(db, ...a), 'a signed-in phone': (...a) => as(PHONE, ...a) }
  const put = (table, row) => {
    const columns = Object.keys(row)
    return db.query(`insert into public.${table} (${columns.join(', ')}) values (${columns.map((_, i) => `$${i + 1}`).join(', ')})`,
      Object.values(row))
  }

  before(async () => {
    db = await project()
    await db.query('insert into auth.users (id, email) values ($1, $2), ($3, $4)', [PHONE, null, ADMIN, 'admin@example.test'])
    await db.query('insert into public.admins (user_id, email) values ($1, $2)', [ADMIN, 'admin@example.test'])
    for (const s of sample.stickers) {
      // Where a sticker comes from is worked out by the database, so the sample's answer needs a real source behind it.
      let source_id = null
      if (s.origin !== 'ours') {
        source_id = randomUUID()
        await put('source_images', { id: source_id, sha256: 'f'.repeat(63) + s.id.at(-1), storage_path: s.id, mime: 'image/webp', bytes: 1000, site: 'x',
          collector: s.origin === 'person' ? 'creator' : 'handnavigate' })
      }
      if (s.origin === 'person') {
        await db.query('insert into public.creator_profiles (user_id) values ($1)', [PHONE])
        await db.query('insert into public.sticker_submissions (creator_id, ai_generated, source_id) select id, $1, $2 from public.creator_profiles', [s.ai_generated, source_id])
      }
      await put('stickers', { ...s, source_id, status: 'published', recipe: 'caption', bytes: 1000, review_note: 'private note', quality_signals: { secret: 1 } })
    }
    await put('stickers', { id: HIDDEN, kind: 'static', rating: 'general', status: 'held', recipe: 'direct', bytes: 1000,
      caption: 'held chai', file_path: 'sample/held.webp', sha256: 'e'.repeat(64) })
    for (const { sticker_count: _count, cover_path, version: _version, updated_at: _at, ...p } of sample.packs) {
      const cover = sample.stickers.find((s) => s.file_path === cover_path).id
      await put('packs', { ...p, status: 'published', cover_sticker_id: cover })
      for (const [position, sticker_id] of [...sample.pack_stickers[p.id], HIDDEN].entries()) await put('pack_items', { pack_id: p.id, sticker_id, position })
    }
  })
  after(() => db.close())

  test('the catalogue views run as their owner, without the barrier that made search take 25 seconds', async () => {
    const { rows } = await db.query(`select relname, reloptions from pg_class where relnamespace = 'public'::regnamespace and relname = any($1)`, [VIEWS])
    assert.equal(rows.length, VIEWS.length)
    for (const { relname, reloptions } of rows) {
      assert.ok(!reloptions?.some((o) => /security_invoker=(on|true)/.test(o)), `${relname} reads with its owner's rights`)
      if (relname !== 'discover_creators') assert.ok(!reloptions?.some((o) => /security_barrier=(on|true)/.test(o)), `${relname} stays fast`)
    }
  })

  test('the views have the contract\'s columns and types, no more and no fewer', async () => {
    for (const view of VIEWS) {
      const { rows } = await db.query(`select attname as name, format_type(atttypid, atttypmod) as type from pg_attribute
        where attrelid = $1::regclass and attnum > 0 and not attisdropped order by attnum`, [`public.${view}`])
      assert.deepEqual(Object.fromEntries(rows.map((r) => [r.name, r.type])),
        Object.fromEntries(Object.entries(catalogue.views[view]).map(([name, f]) => [name, f.type])), view)
    }
  })

  test('the sample data is what the platform really answers, held stickers left out', async () => {
    for (const [who, read] of Object.entries(readers)) {
      const rows = await read('select * from public.discover_stickers order by id')
      const plain = rows.map(({ feed_score, uses_7d, published_at, ...r }) => {
        assert.ok(Number.isInteger(feed_score) && uses_7d === 0, who)
        return { ...r, published_at: published_at.toISOString().replace('.000Z', '+00:00') }
      })
      const key = (r) => Object.fromEntries(Object.entries(r).sort())
      assert.deepEqual(plain.map(key), sample.stickers.map(key), who)
      for (const [name, field] of Object.entries(catalogue.views.discover_stickers)) {
        if (field.always) assert.ok(rows.every((r) => r[name] !== null), `${name} is always there`)
      }
      const [pack] = await read('select * from public.discover_packs')
      for (const name of ['id', 'title', 'kind', 'rating', 'category', 'sticker_count', 'cover_path']) assert.equal(pack[name], sample.packs[0][name], name)
      const inside = await read('select id from public.discover_pack_stickers($1)', [pack.id])
      assert.deepEqual(inside.map((r) => r.id), sample.pack_stickers[pack.id], who)
    }
  })

  test('how a sticker was made cannot be read by the public key or a signed-in phone', async () => {
    for (const column of ['recipe', 'source_id', 'quality_signals', 'review_note', 'embedding', '*']) {
      await assert.rejects(asAnon(db, `select ${column} from public.stickers`), /permission denied/, column)
      assert.deepEqual(await as(PHONE, `select ${column} from public.stickers`), [], `${column}: a phone finds no row`)
    }
    for (const table of ['packs', 'pack_items']) {
      await assert.rejects(asAnon(db, `select * from public.${table}`), /permission denied/)
      assert.deepEqual(await as(PHONE, `select * from public.${table}`), [])
    }
  })

  test('nobody can write through the views', async () => {
    const id = sample.stickers[0].id
    for (const [who, run] of Object.entries(readers)) {
      for (const sql of [`update public.discover_stickers set caption = 'x' where id = '${id}'`, `delete from public.discover_stickers where id = '${id}'`,
        `insert into public.discover_stickers (id, file_path) values (gen_random_uuid(), 'x')`, `update public.discover_packs set title = 'x'`,
        'delete from public.discover_packs']) await assert.rejects(run(sql), /permission denied/, `${who}: ${sql}`)
    }
    assert.equal((await db.query('select caption from public.stickers where id = $1', [id])).rows[0].caption, sample.stickers[0].caption)
  })

  test('without signing in, only the catalogue views can be read, and nothing can be written', async () => {
    const { rows } = await db.query(`select c.relname as name, p as right from pg_class c join pg_namespace n on n.oid = c.relnamespace
      cross join unnest(array['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) p
      where n.nspname = 'public' and c.relkind in ('r', 'v', 'm', 'p') and has_table_privilege('anon', c.oid, p)`)
    assert.deepEqual(rows.map((r) => `${r.name} ${r.right}`).sort(), VIEWS.map((v) => `${v} SELECT`).sort())
  })

  test('every function a phone can call is in a contract, with the same arguments', async () => {
    const { rows } = await db.query(`select p.proname as name, has_function_privilege('anon', p.oid, 'execute') as anon,
        (select coalesce(array_agg(a.name order by a.n), '{}') from unnest(p.proargnames, p.proargmodes) with ordinality a(name, mode, n)
          where coalesce(a.mode, 'i') = 'i') as args
      from pg_proc p join pg_namespace n on n.oid = p.pronamespace
      where n.nspname = 'public' and p.prorettype <> 'trigger'::regtype and has_function_privilege('authenticated', p.oid, 'execute')
        and not exists (select 1 from pg_depend d where d.objid = p.oid and d.deptype = 'e')`)
    const named = { ...catalogue.functions, ...account.actions, ...admin.actions }
    const own = Object.keys(account.used_by_the_database_itself)
    assert.deepEqual(rows.map((r) => r.name).sort(), [...Object.keys(named), ...own].sort())
    for (const r of rows) if (named[r.name]) assert.deepEqual(r.args, named[r.name].args, r.name)
    // Without signing in: the catalogue, and asking "am I an admin?".
    assert.deepEqual(rows.filter((r) => r.anon).map((r) => r.name).sort(), [...Object.keys(catalogue.functions), 'is_admin'].sort())
  })

  test('an admin still reads and changes the tables; a phone changes nothing and is refused every admin action', async () => {
    const id = sample.stickers[1].id
    assert.equal((await as(ADMIN, 'select recipe from public.stickers')).length, sample.stickers.length + 1)
    assert.equal((await as(ADMIN, `update public.stickers set caption = caption where id = $1 returning id`, [id])).length, 1)
    assert.equal((await as(PHONE, `update public.stickers set caption = 'x' where id = $1 returning id`, [id])).length, 0)
    assert.equal((await as(PHONE, 'select public.is_admin() as yes'))[0].yes, false)
    for (const [name, { args }] of Object.entries(admin.actions)) {
      if (name === 'is_admin') continue
      await assert.rejects(as(PHONE, `select * from public.${name}(${args.map((a) => `${a} => null`).join(', ')})`), /admin|not allowed|permission/i, name)
    }
  })
})
