import { createClient } from '@supabase/supabase-js'
import { describe, expect, it } from 'vitest'
import { demoPacks, supabasePacks } from './packs'
import { seedDemoDb } from './demo/fixtures'
import { demoSources, supabaseSources } from './sources'
import { demoStickers } from './stickers'

function recorder(rows: unknown[]) {
  const calls: URL[] = []
  const client = createClient('https://demo-project.supabase.co', 'test-publishable-key', {
    accessToken: async () => 'test-access-token',
    global: {
      async fetch(input) {
        calls.push(new URL(String(input)))
        return Response.json(rows)
      },
    },
  })
  return { client, calls }
}

const db = () => seedDemoDb({ now: new Date('2026-11-05T09:30:00Z') })
const at = (day: number) => `2027-01-0${day}T00:00:00.000Z`

describe('the newest picture from Pinterest', () => {
  it('counts only the Pinterest collector, not the own search or uploads', async () => {
    const data = db()
    const row = data.sources[0]
    data.sources = [
      { ...row, id: 'a', collector: 'handnavigate', collected_at: at(1) },
      { ...row, id: 'b', collector: 'harvest', collected_at: at(2) },
      { ...row, id: 'c', collector: 'admin', collected_at: at(3) },
    ]
    expect(await demoSources(data).lastCollected()).toBe(at(1))
    data.sources = data.sources.slice(1)
    expect(await demoSources(data).lastCollected()).toBeNull()
  })

  it('asks the database for the same', async () => {
    const { client, calls } = recorder([{ collected_at: at(1) }])
    expect(await supabaseSources(client).lastCollected()).toBe(at(1))
    expect(calls[0].searchParams.get('collector')).toBe('eq.handnavigate')
    expect(calls[0].searchParams.get('order')).toBe('collected_at.desc')
    expect(calls[0].searchParams.get('limit')).toBe('1')
  })
})

describe('the newest pack the factory brought out', () => {
  it('counts packs that publish by themselves, whatever became of them since', async () => {
    const data = db()
    const pack = data.packs[0]
    data.packs = [
      { ...pack, id: 'a', pack_type: 'series', status: 'published', published_at: at(1) },
      { ...pack, id: 'b', pack_type: 'series', status: 'hidden', published_at: at(2) },
      { ...pack, id: 'c', pack_type: 'manual', status: 'published', published_at: at(3) },
    ]
    expect(await demoPacks(data).lastPublished()).toBe(at(2))
    data.packs = data.packs.slice(2)
    expect(await demoPacks(data).lastPublished()).toBeNull()
  })

  it('asks the database for the same', async () => {
    const { client, calls } = recorder([])
    expect(await supabasePacks(client).lastPublished()).toBeNull()
    expect(calls[0].searchParams.get('pack_type')).toBe('eq.series')
    expect(calls[0].searchParams.has('status')).toBe(false)
    expect(calls[0].searchParams.get('published_at')).toBe('not.is.null')
    expect(calls[0].searchParams.get('order')).toBe('published_at.desc')
  })
})

describe('the stickers made from a picture (demo)', () => {
  it('come newest first', async () => {
    const data = db()
    const row = data.stickers[0]
    data.stickers = [{ ...row, id: 'old', source_id: 'p', created_at: at(1) }, { ...row, id: 'new', source_id: 'p', created_at: at(2) }]
    expect((await demoStickers(data).bySource('p')).map((s) => s.id)).toEqual(['new', 'old'])
  })
})
