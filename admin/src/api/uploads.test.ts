import { describe, expect, it } from 'vitest'
import { SOURCE_COLLECTIONS, collectionUpdate, creatorName } from '../lib/sourceCatalog'
import { createDemoApi } from './compose'
import { seedDemoDb } from './demo/fixtures'
import { WAITING_STATUSES } from './types'

const PAGE = { offset: 0, limit: 500 }

describe('user uploads and waiting pictures', () => {
  const api = createDemoApi(seedDemoDb({ now: new Date('2026-11-05T09:30:00Z') }))

  it('lists only app users’ pictures, with their creator names', async () => {
    const view = SOURCE_COLLECTIONS.find((c) => c.id === 'uploads')!
    expect(collectionUpdate(view)).toMatchObject({ collector: 'creator', status: null })
    const { rows, total } = await api.sources.list({ collector: 'creator' }, PAGE)
    expect(total).toBe(3)
    expect(rows.every((r) => creatorName(r)?.startsWith('maker_'))).toBe(true)
  })

  it('names nobody for other collectors', () => {
    expect(creatorName({ collector: 'handnavigate', author: 'someone' })).toBeNull()
    expect(creatorName({ collector: 'creator', author: null })).toBeNull()
  })

  it('counts "waiting" as every picture the worker has not read', async () => {
    const counts = await api.sources.countByStatus()
    const waiting = await api.sources.list({ status: 'waiting' }, PAGE)
    expect(waiting.total).toBe(WAITING_STATUSES.reduce((n, s) => n + counts[s], 0))
    expect(waiting.total).toBeGreaterThan(0)
    expect(waiting.rows.every((r) => WAITING_STATUSES.includes(r.status))).toBe(true)
  })
})
