// The packs a sticker is in, asked before it is removed everywhere (task 49).
import { createClient } from '@supabase/supabase-js'
import { describe, expect, it } from 'vitest'
import { createDemoApi } from './compose'
import { seedDemoDb } from './demo/fixtures'
import { supabasePacks } from './packs'

describe('packs that hold a sticker', () => {
  it('reads them from the database, leaving out what cannot be read', async () => {
    const pack = { id: 'p1', title: 'Office', status: 'published', sticker_count: 3 }
    let asked = ''
    const fetch = async (input: RequestInfo | URL) => {
      asked = decodeURIComponent(input instanceof Request ? input.url : String(input))
      return new Response(JSON.stringify([{ pack }, { pack: null }]), { status: 200, headers: { 'content-type': 'application/json' } })
    }
    const sb = createClient('https://demo-project.supabase.co', 'test-publishable-key', { accessToken: async () => 'token', global: { fetch } })
    expect(await supabasePacks(sb).holding('s1')).toEqual([pack])
    expect(asked).toContain('/rest/v1/pack_items?select=pack:packs(id,title,status,sticker_count)&sticker_id=eq.s1')
  })

  it('does the same with the made-up data', async () => {
    const db = seedDemoDb()
    const item = db.packItems[0]
    const packs = await createDemoApi(db).packs.holding(item.sticker_id)
    expect(packs.map((p) => p.id)).toContain(item.pack_id)
    expect(packs.length).toBe(new Set(db.packItems.filter((i) => i.sticker_id === item.sticker_id).map((i) => i.pack_id)).size)
  })
})
