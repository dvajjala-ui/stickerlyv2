import { describe, expect, it } from 'vitest'
import type { SourceOutcome } from '../api/types'
import { bucketOf, summariseYield, topicYield } from './yield'

const row = (site: string, status: string, collector = 'harvest', topic: string | null = null): SourceOutcome => ({
  site,
  collector,
  status: status as SourceOutcome['status'],
  topic_hint: topic,
  collected_at: '2026-12-03T00:00:00.000Z',
})

describe('bucketOf', () => {
  it('maps every source status to pending, made or dropped', () => {
    expect(['new', 'screened', 'analyzing', 'analyzed'].map(bucketOf)).toEqual(['pending', 'pending', 'pending', 'pending'])
    expect(bucketOf('used')).toBe('made')
    expect(['rejected', 'failed', 'taken_down'].map(bucketOf)).toEqual(['dropped', 'dropped', 'dropped'])
  })
})

describe('summariseYield', () => {
  it('groups by site and collector, counts buckets and computes the rate over decided rows only', () => {
    const rows = [
      row('openverse', 'used'),
      row('openverse', 'used'),
      row('openverse', 'rejected'),
      row('openverse', 'new'),
      row('pinterest', 'rejected', 'handnavigate'),
      row('pinterest', 'new', 'handnavigate'),
      row('imgflip', 'new'),
    ]
    expect(summariseYield(rows)).toEqual([
      { key: 'openverse', collector: 'harvest', total: 4, pending: 1, made: 2, dropped: 1, ratePct: 67 },
      { key: 'pinterest', collector: 'handnavigate', total: 2, pending: 1, made: 0, dropped: 1, ratePct: 0 },
      { key: 'imgflip', collector: 'harvest', total: 1, pending: 1, made: 0, dropped: 0, ratePct: null },
    ])
  })

  it('keeps one site collected by two collectors apart', () => {
    const out = summariseYield([row('imgflip', 'used', 'harvest'), row('imgflip', 'used', 'handnavigate')])
    expect(out.map((r) => r.collector).sort()).toEqual(['handnavigate', 'harvest'])
  })

  it('is empty for no rows', () => {
    expect(summariseYield([])).toEqual([])
  })
})

describe('topicYield', () => {
  it('groups by lower-cased topic, skips rows without one and caps the list', () => {
    const rows = [row('a', 'used', 'harvest', 'Owl'), row('a', 'rejected', 'harvest', ' owl '), row('a', 'used', 'harvest', null), row('b', 'new', 'x', 'cat')]
    expect(topicYield(rows)).toEqual([
      { key: 'owl', collector: '', total: 2, pending: 0, made: 1, dropped: 1, ratePct: 50 },
      { key: 'cat', collector: '', total: 1, pending: 1, made: 0, dropped: 0, ratePct: null },
    ])
    expect(topicYield(rows, 1)).toHaveLength(1)
  })
})
