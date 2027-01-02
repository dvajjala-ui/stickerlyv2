import { describe, expect, it } from 'vitest'
import { createDemoApi } from '../api/compose'
import { seedDemoDb } from '../api/demo/fixtures'
import type { Page, PageReq } from '../api/types'
import { keptPage } from './paging'

const NOW = new Date('2026-11-05T09:30:00Z')
const LATER = '2026-11-06T00:00:00.000Z'
const SIZE = 5

function setup() {
  const db = seedDemoDb({ now: NOW })
  return { db, api: createDemoApi(db) }
}

describe('paging while rows arrive and leave', () => {
  // Only the ids matter here, so the four lists share one shape.
  type List = { load: (req: PageReq) => Promise<Page<{ id: string }>>; arrive: () => void; leave: (id: string) => void }
  const lists: Record<'pictures' | 'pictures by score' | 'stickers' | 'packs', () => List> = {
    pictures: () => {
      const { db, api } = setup()
      return {
        load: (req: PageReq) => api.sources.list({}, req),
        arrive: () => db.sources.push({ ...db.sources[0], id: 'new-row', collected_at: LATER }),
        leave: (id: string) => { db.sources = db.sources.filter((r) => r.id !== id) },
      }
    },
    'pictures by score': () => {
      const { db, api } = setup()
      return {
        load: (req: PageReq) => api.sources.list({ sort: 'score' }, req),
        arrive: () => db.sources.push({ ...db.sources[0], id: 'new-row', sticker_score: 11, collected_at: LATER }),
        leave: (id: string) => { db.sources = db.sources.filter((r) => r.id !== id) },
      }
    },
    stickers: () => {
      const { db, api } = setup()
      return {
        load: (req: PageReq) => api.stickers.list({ sort: 'created' }, req),
        arrive: () => db.stickers.push({ ...db.stickers[0], id: 'new-row', created_at: LATER }),
        leave: (id: string) => { db.stickers = db.stickers.filter((r) => r.id !== id) },
      }
    },
    packs: () => {
      const { db, api } = setup()
      return {
        load: (req: PageReq) => api.packs.list({}, req),
        arrive: () => db.packs.push({ ...db.packs[0], id: 'new-row', updated_at: LATER }),
        leave: (id: string) => { db.packs = db.packs.filter((r) => r.id !== id) },
      }
    },
  }

  it.each(Object.keys(lists) as (keyof typeof lists)[])('neither repeats nor skips %s', async (name) => {
    const list = lists[name]()
    const all = (await list.load({ offset: 0, limit: 1000 })).rows.map((r) => r.id)
    const first = await keptPage(name, 0, SIZE, list.load)
    list.arrive()
    const second = await keptPage(name, SIZE, SIZE, list.load)
    expect(second.rows.map((r) => r.id)).toEqual(all.slice(SIZE, SIZE * 2))
    // A row of the page on screen is taken away: the next page still starts where this one ended.
    list.leave(first.rows[0].id)
    list.leave(second.rows[0].id)
    const third = await keptPage(name, SIZE * 2, SIZE, list.load)
    expect(third.rows.map((r) => r.id)).toEqual(all.slice(SIZE * 2, SIZE * 3))
  })
})
