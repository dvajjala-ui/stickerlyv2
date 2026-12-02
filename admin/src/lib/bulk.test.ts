import { describe, expect, it } from 'vitest'
import {
  BULK_BATCH,
  bulkReport,
  canOfferAllMatching,
  collectAll,
  confirmText,
  needsConfirm,
  runBatches,
  statusFor,
} from './bulk'

const ids = (n: number, from = 0) => Array.from({ length: n }, (_, i) => `id-${from + i}`)

describe('runBatches', () => {
  it('splits into batches, collects what each reports changed and de-duplicates ids', async () => {
    const seen: number[] = []
    const out = await runBatches([...ids(250), 'id-0'], async (batch) => {
      seen.push(batch.length)
      return batch.slice(1) // the API skipped one row per batch
    })
    expect(seen).toEqual([BULK_BATCH, BULK_BATCH, 50])
    expect(out.done).toHaveLength(247)
    expect(out.failed).toEqual([])
  })

  it('records a failed batch and still runs the rest', async () => {
    let call = 0
    const out = await runBatches(
      ids(5),
      async (batch) => {
        if (++call === 2) throw new Error('boom')
        return batch
      },
      2,
    )
    expect(out.done).toEqual(['id-0', 'id-1', 'id-4'])
    expect(out.failed).toEqual([{ ids: ['id-2', 'id-3'], message: 'boom' }])
  })

  it('does nothing for an empty list', async () => {
    expect(await runBatches([], () => Promise.reject(new Error('never')))).toEqual({ done: [], failed: [] })
  })
})

describe('statusFor', () => {
  it('archives stickers as rejected and packs as archived', () => {
    expect(statusFor('sticker', 'archive')).toBe('rejected')
    expect(statusFor('pack', 'archive')).toBe('archived')
    expect(statusFor('sticker', 'draft')).toBe('draft')
    expect(statusFor('pack', 'publish')).toBe('published')
  })
})

describe('confirmation', () => {
  it('always confirms delete and says the count and that it cannot be undone', () => {
    expect(needsConfirm('delete', 1)).toBe(true)
    const text = confirmText('sticker', 'delete', 42)
    expect(text).toContain('42 stickers')
    expect(text).toContain('cannot be undone')
    expect(confirmText('pack', 'delete', 1)).toContain('1 pack?')
  })

  it('confirms only large publishes and never archive or draft', () => {
    expect(needsConfirm('publish', 25)).toBe(false)
    expect(needsConfirm('publish', 26)).toBe(true)
    expect(needsConfirm('archive', 5000)).toBe(false)
    expect(needsConfirm('draft', 5000)).toBe(false)
  })
})

describe('canOfferAllMatching', () => {
  it('needs the whole page selected and more rows than the page', () => {
    expect(canOfferAllMatching(60, 60, 200)).toBe(true)
    expect(canOfferAllMatching(59, 60, 200)).toBe(false)
    expect(canOfferAllMatching(60, 60, 60)).toBe(false)
    expect(canOfferAllMatching(0, 0, 0)).toBe(false)
  })
})

describe('bulkReport', () => {
  it('reports a clean run as ok', () => {
    expect(bulkReport('Archived', 3, { done: ids(3), failed: [] })).toEqual({ message: 'Archived 3', tone: 'ok' })
  })

  it('counts rows the API skipped and rows in failed batches separately', () => {
    const r = bulkReport('Deleted', 10, { done: ids(5), failed: [{ ids: ids(3, 5), message: 'network error' }] })
    expect(r.tone).toBe('error')
    expect(r.message).toBe('Deleted 5 of 10 · 2 not changed (taken down, or not allowed for this account) · 3 failed: network error')
  })

  it('adds rows held back before sending', () => {
    const r = bulkReport('Published', 4, { done: ids(4), failed: [] }, { count: 2, why: 'fewer than 3 live stickers' })
    expect(r.message).toBe('Published 4 of 6 · 2 skipped: fewer than 3 live stickers')
    expect(r.tone).toBe('error')
  })
})

describe('collectAll', () => {
  const table = (n: number) => async (offset: number, limit: number) => ({
    rows: ids(n)
      .slice(offset, offset + limit)
      .map((id) => ({ id })),
    total: n,
  })

  it('pages through every matching row', async () => {
    const all = await collectAll(table(450))
    expect(all.rows).toHaveLength(450)
    expect(all.truncated).toBe(false)
    expect(all.total).toBe(450)
  })

  it('stops at the cap and says so', async () => {
    const all = await collectAll(table(450), 300)
    expect(all.rows).toHaveLength(300)
    expect(all.truncated).toBe(true)
    expect(all.total).toBe(450)
  })

  it('handles an empty result and de-duplicates rows that shifted between pages', async () => {
    expect(await collectAll(table(0))).toEqual({ rows: [], total: 0, truncated: false })
    const shifting = async (offset: number) => ({ rows: [{ id: 'a' }, { id: `b${offset}` }], total: 400 })
    const all = await collectAll(shifting)
    expect(all.rows.map((r) => r.id)).toEqual(['a', 'b0', 'b200'])
  })
})
