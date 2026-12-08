import { describe, expect, it } from 'vitest'
import { createDemoApi } from '../api/compose'
import { seedDemoDb } from '../api/demo/fixtures'
import {
  BULK_BATCH,
  CONFIRM_FROM,
  bulkReport,
  canOfferAllMatching,
  collectAll,
  confirmText,
  needsConfirm,
  planTakeDown,
  runBatches,
  runTakeDown,
  statusFor,
  takeDownConfirmText,
  takeDownReport,
  takenDownText,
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

  it('confirms taking down more than 25 stickers at once, like publishing', () => {
    expect(CONFIRM_FROM).toBe(25)
    expect(needsConfirm('takedown', 25)).toBe(false)
    expect(needsConfirm('takedown', 26)).toBe(true)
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

describe('bulk take down', () => {
  const sticker = (id: string, status = 'published') => ({ id, status, caption: `cap ${id}` })

  it('skips stickers already taken down, counts them, and sends every other sticker once', () => {
    const plan = planTakeDown([sticker('a'), sticker('b', 'taken_down'), sticker('a'), sticker('c', 'hidden'), sticker('d', 'taken_down')])
    expect(plan.send.map((r) => r.id)).toEqual(['a', 'c'])
    expect(plan.skipped.map((r) => r.id)).toEqual(['b', 'd'])
    expect(takeDownConfirmText(plan, 'copyright')).toBe(
      'Take down 2 stickers (reason: copyright)? They leave Discover and every pack, and their pictures are blocked from being collected again. 2 already taken down are skipped.',
    )
    expect(takeDownConfirmText(planTakeDown([sticker('x')]), 'other')).toBe(
      'Take down 1 sticker (reason: other)? It leaves Discover and every pack, and its picture is blocked from being collected again.',
    )
  })

  it('keeps going after a failed call and returns the failed rows with their messages', async () => {
    const sent: string[] = []
    const out = await runTakeDown(planTakeDown(['a', 'b', 'c', 'd'].map((id) => sticker(id))), async (id) => {
      sent.push(id)
      if (id === 'b' || id === 'd') throw new Error('network error')
    })
    expect(sent).toEqual(['a', 'b', 'c', 'd'])
    expect(out.done.map((r) => r.id)).toEqual(['a', 'c'])
    expect(out.failed.map((f) => [f.row.id, f.message])).toEqual([['b', 'network error'], ['d', 'network error']])
    expect(out.skipped).toBe(0)
  })

  it('says how many went down, failed (only those stay selected) and were skipped', () => {
    const row = (id: string) => sticker(id)
    expect(takeDownReport({ done: [row('a'), row('b')], failed: [], skipped: 0 })).toEqual({ message: '2 taken down · fingerprints recorded', tone: 'ok' })
    expect(takeDownReport({ done: [row('a')], failed: [], skipped: 3 })).toEqual({ message: '1 taken down · fingerprints recorded · 3 skipped (already taken down)', tone: 'ok' })
    expect(takeDownReport({ done: [row('a')], failed: [{ row: row('b'), message: 'x' }], skipped: 1 })).toEqual({
      message: '1 taken down · fingerprints recorded · 1 failed (see list); only those stay selected · 1 skipped (already taken down)',
      tone: 'error',
    })
    expect(takeDownReport({ done: [], failed: [{ row: row('b'), message: 'x' }], skipped: 0 }).message).toBe('0 taken down · 1 failed (see list); only those stay selected')
    expect(takeDownReport({ done: [], failed: [], skipped: 2 }).message).toBe('Nothing to take down: 2 stickers already taken down')
  })

  it('after a partial failure, a retry of the failed rows records each fingerprint once and never re-sends a taken-down sticker (demo)', async () => {
    const db = seedDemoDb({ now: new Date('2026-12-09T06:00:00Z') })
    const api = createDemoApi(db)
    const down = db.stickers.find((s) => s.status === 'taken_down')!
    const downNote = down.review_note
    const live = db.stickers.filter((s) => s.status === 'published').slice(0, 5)
    // "Select all matching" with no status filter: the selection also holds a sticker that is already down.
    const selected = await api.stickers.byIds([down.id, ...live.map((s) => s.id)])
    const flaky = new Set([live[1].id, live[3].id])
    const sent: string[] = []
    const takeDown = async (id: string) => {
      sent.push(id)
      if (flaky.has(id)) throw new Error('Take down: network error, check your connection')
      await api.takedowns.takeDown('sticker', id, 'admin:copyright')
    }

    const first = await runTakeDown(planTakeDown(selected), takeDown)
    expect(first.skipped).toBe(1)
    expect(first.done).toHaveLength(3)
    expect(first.failed.map((f) => f.row.id).sort()).toEqual([...flaky].sort())
    expect(sent).not.toContain(down.id)

    // What stays selected is the failed rows, so the retry sends only those.
    flaky.clear()
    sent.length = 0
    const retry = await runTakeDown(planTakeDown(first.failed.map((f) => f.row)), takeDown)
    expect(sent.sort()).toEqual([live[1].id, live[3].id].sort())
    expect(retry.done).toHaveLength(2)

    for (const s of live) {
      expect(db.stickers.find((x) => x.id === s.id)).toMatchObject({ status: 'taken_down', review_note: 'admin:copyright' })
      expect(db.takedowns.filter((t) => t.sha256 === s.sha256)).toHaveLength(1)
    }
    expect(down.review_note).toBe(downNote)
    // Read again, the whole first selection is down and would all be skipped.
    expect(planTakeDown(await api.stickers.byIds(selected.map((s) => s.id))).skipped).toHaveLength(6)
  })
})

describe('take down wording', () => {
  it('keeps the sticker wording and never claims a fingerprint for a pack', () => {
    expect(takenDownText('sticker', 1)).toBe('Taken down · fingerprint recorded · 1 report closed')
    expect(takenDownText('sticker', 3)).toBe('Taken down · fingerprint recorded · 3 reports closed')
    expect(takenDownText('pack', 2)).toBe('Pack taken down · its stickers stay as they are · 2 reports closed')
    expect(takenDownText('pack', 1)).not.toMatch(/fingerprint/)
  })
})
