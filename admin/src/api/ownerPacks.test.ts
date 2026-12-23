import { createClient } from '@supabase/supabase-js'
import { describe, expect, it } from 'vitest'
import { makeWebp } from '../lib/zipFixture'
import { emptyDemoDb } from './demo/db'
import { demoOwnerPacks, supabaseOwnerPacks, type NewOwnerPack } from './ownerPacks'

const file = (n: number) => ({ sha256: String(n).padStart(64, '0'), name: `${n}.webp`, bytes: makeWebp({ seed: n }) })
const pack = (files = [1, 2, 3].map(file)): NewOwnerPack => ({
  title: '  Office   reactions ', volume: 1, kind: 'static', rating: 'general', category: 'office', sourceUrl: ' ', aiGenerated: false, files,
})

describe('owner packs', () => {
  it('keeps sent files and finds the missing ones again in demo', async () => {
    const db = emptyDemoDb()
    db.takedowns = [{ sha256: file(9).sha256 } as (typeof db.takedowns)[number]]
    const api = demoOwnerPacks(db)
    await expect(api.create(pack([file(1)]))).rejects.toThrow(/3 to 30/)
    const ids = await api.create(pack())
    await api.send(ids.get(file(1).sha256)!, file(1).bytes)
    expect((await api.check([1, 2, 9, 50].map((n) => file(n).sha256))).map((k) => k.state)).toEqual(['sent', 'resume', 'taken_down'])
    await expect(api.create(pack([file(3), file(4), file(5)]))).rejects.toThrow(/already here/)
    let list = await api.list()
    expect([list.waiting, list.packs[0].title, list.packs[0].items.map((i) => i.sent)]).toEqual([1, 'Office reactions', [true, false, false]])
    expect(await api.dropUnsent(list.packs[0].id)).toBe(2)
    await api.rename(list.packs[0].id, 'Boss')
    list = await api.list()
    expect([list.packs[0].title, list.packs[0].items.length]).toEqual(['Boss', 1])
  })

  it('registers the pack, then sends each file once to its own private path', async () => {
    const calls: { path: string; body: unknown; upsert: string | null }[] = []
    let conflict = false
    const client = createClient('https://demo-project.supabase.co', 'test-publishable-key', {
      accessToken: async () => 'token',
      global: {
        async fetch(input, init) {
          const path = new URL(String(input)).pathname
          const json = typeof init?.body === 'string'
          calls.push({ path, body: json ? JSON.parse(init.body as string) : null, upsert: new Headers(init?.headers).get('x-upsert') })
          if (path.includes('/storage/')) return conflict ? Response.json({ statusCode: '409', error: 'Duplicate', message: 'The resource already exists' }, { status: 400 }) : Response.json({ Key: 'k', Id: 'i' })
          return Response.json([{ item_id: 'item-1', item_sha256: file(1).sha256 }])
        },
      },
    })
    const api = supabaseOwnerPacks(client)
    expect((await api.create(pack())).get(file(1).sha256)).toBe('item-1')
    expect(calls[0].path).toBe('/rest/v1/rpc/create_owner_pack')
    expect(calls[0].body).toMatchObject({ p_title: 'Office reactions', p_source_url: null, p_items: [{ sha256: file(1).sha256, bytes: file(1).bytes.length, label: '1.webp' }, {}, {}] })
    await api.send('item-1', file(1).bytes)
    expect([calls[1].path, calls[1].upsert]).toEqual(['/storage/v1/object/sources/owner/item-1.webp', 'false'])
    conflict = true
    await api.send('item-1', file(1).bytes) // already there: fine
  })
})
