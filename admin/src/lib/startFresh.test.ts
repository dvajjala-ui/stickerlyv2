import { beforeEach, describe, expect, it } from 'vitest'
import { createDemoApi, type Api } from '../api/compose'
import type { DemoDb } from '../api/demo/db'
import { seedDemoDb } from '../api/demo/fixtures'
import type { StickerStatus } from '../api/types'
import { ARCHIVE_NOTE } from './bulkPublish'
import {
  CANARY_SIZE, FULL_SCOPE, bucketOf, confirmPhrase, fileOf, phraseMatches, planPackCleanup, planWipe, previewPacks, readCatalogue, runWipe,
  statusesToDelete, sumCounts, summarize, type WipeApi, type WipeRow,
} from './startFresh'

let n = 0
const row = (status: StickerStatus, over: Partial<WipeRow> = {}): WipeRow => ({
  id: `s${++n}`, status, review_note: null, file_path: `2026/12/${n}.webp`, ...over,
})
const sample = (): WipeRow[] => [
  row('published'), row('published'), row('draft'), row('held'),
  row('draft', { review_note: ARCHIVE_NOTE }), row('held', { review_note: `a,${ARCHIVE_NOTE}` }),
  row('rejected'), row('taken_down'), row('taken_down'),
]

describe('counting', () => {
  it('buckets by what the owner sees, archived only for waiting rows carrying the stamp', () => {
    expect(bucketOf({ status: 'draft', review_note: ARCHIVE_NOTE })).toBe('archived')
    expect(bucketOf({ status: 'held', review_note: `x,${ARCHIVE_NOTE}` })).toBe('archived')
    expect(bucketOf({ status: 'published', review_note: ARCHIVE_NOTE })).toBe('published')
    expect(bucketOf({ status: 'rejected', review_note: ARCHIVE_NOTE })).toBe('rejected')
    expect(bucketOf({ status: 'draft', review_note: 'bulk-archived-2026-12-04' })).toBe('draft')
  })

  it('counts every status and states the total exactly', () => {
    const plan = planWipe(sample(), FULL_SCOPE)
    expect(plan.all).toEqual({ published: 2, draft: 1, held: 1, hidden: 0, archived: 2, rejected: 1, taken_down: 2 })
    expect(sumCounts(plan.all)).toBe(9)
  })
})

describe('selection', () => {
  it('defaults to everything', () => {
    const rows = sample()
    const plan = planWipe(rows, FULL_SCOPE)
    expect(plan.selected.map((r) => r.id)).toEqual(rows.map((r) => r.id))
    expect(sumCounts(plan.keeping)).toBe(0)
    expect(plan.statuses).toEqual(['published', 'draft', 'held', 'hidden', 'rejected', 'taken_down'])
  })

  it('never selects rejected rows when they are kept, and nothing else changes', () => {
    const plan = planWipe(sample(), { keepRejected: true, keepTakenDown: false })
    expect(plan.selected.some((r) => r.status === 'rejected')).toBe(false)
    expect(plan.selected).toHaveLength(8)
    expect(plan.keeping.rejected).toBe(1)
    expect(plan.deleting.taken_down).toBe(2)
  })

  it('never selects taken-down rows when they are kept', () => {
    const plan = planWipe(sample(), { keepRejected: false, keepTakenDown: true })
    expect(plan.selected.some((r) => r.status === 'taken_down')).toBe(false)
    expect(plan.keeping.taken_down).toBe(2)
    expect(plan.statuses).not.toContain('taken_down')
  })

  it('keeping both leaves only live, waiting and archived rows, and the statuses sent with every delete exclude both', () => {
    const plan = planWipe(sample(), { keepRejected: true, keepTakenDown: true })
    expect(new Set(plan.selected.map((r) => r.status))).toEqual(new Set(['published', 'draft', 'held']))
    expect(plan.deleting.archived).toBe(2)
    expect(statusesToDelete({ keepRejected: true, keepTakenDown: true })).toEqual(['published', 'draft', 'held', 'hidden'])
    expect(sumCounts(plan.deleting) + sumCounts(plan.keeping)).toBe(sumCounts(plan.all))
  })

  it('selects each row once and knows where its file lives', () => {
    const a = row('published')
    const clip = row('draft', { file_path: 'clip-review/x.webp' })
    const plan = planWipe([a, a, clip], FULL_SCOPE)
    expect(plan.selected).toHaveLength(2)
    expect(fileOf(a)).toEqual({ bucket: 'stickers', path: a.file_path })
    expect(fileOf(clip)).toEqual({ bucket: 'sources', path: 'clip-review/x.webp' })
  })
})

describe('typed confirmation', () => {
  it('is tied to the count on screen and forgiving only about case and spacing', () => {
    expect(confirmPhrase(10)).toBe('delete 10 stickers')
    expect(confirmPhrase(1)).toBe('delete 1 sticker')
    expect(phraseMatches('  Delete  10 STICKERS ', 10)).toBe(true)
    expect(phraseMatches('delete 10 stickers', 9)).toBe(false)
    expect(phraseMatches('delete', 10)).toBe(false)
    expect(phraseMatches('yes', 10)).toBe(false)
    expect(phraseMatches('delete 0 stickers', 0)).toBe(false)
  })
})

describe('planPackCleanup', () => {
  const packs = [
    { id: 'empty', status: 'archived' as const, sticker_count: 0 },
    { id: 'partly', status: 'published' as const, sticker_count: 2 },
    { id: 'down', status: 'taken_down' as const, sticker_count: 0 },
    { id: 'orphan-live', status: 'published' as const, sticker_count: 0 },
    { id: 'none', status: 'draft' as const, sticker_count: 0 },
  ]
  const links = [
    { pack_id: 'empty', sticker_id: 'a' }, { pack_id: 'partly', sticker_id: 'a' }, { pack_id: 'partly', sticker_id: 'b' },
    { pack_id: 'down', sticker_id: 'a' }, { pack_id: 'orphan-live', sticker_id: 'k' },
  ]

  it('removes packs left with no stickers, keeps packs that still hold one and taken-down packs', () => {
    const out = planPackCleanup(packs, links, new Set(['a']))
    expect(out.remove.sort()).toEqual(['empty', 'none'])
    expect(out.keptTakenDown).toBe(1)
    expect(out.remove).not.toContain('partly')
    expect(out.remove).not.toContain('down')
  })

  it('sends a published pack with only non-live stickers back to draft', () => {
    expect(planPackCleanup(packs, links, new Set()).unpublish).toEqual(['orphan-live'])
  })
})

describe('runWipe against the demo API', () => {
  let db: DemoDb
  let api: Api
  beforeEach(() => {
    db = seedDemoDb({ now: new Date('2026-11-05T09:30:00Z') })
    api = createDemoApi(db)
    // make sure the three statuses a wipe must treat carefully exist, with fingerprints for the taken-down ones
    db.stickers[0].status = 'rejected'
    db.stickers[1].status = 'taken_down'
    db.stickers[2].status = 'draft'
    db.stickers[2].review_note = ARCHIVE_NOTE
  })

  const plan = async (scope = FULL_SCOPE) => planWipe((await readCatalogue(api.stickers)).rows, scope)

  it('reads the live catalogue exactly', async () => {
    const cat = await readCatalogue(api.stickers)
    expect(cat.rows).toHaveLength(db.stickers.length)
    expect(cat.total).toBe(db.stickers.length)
    expect(cat.unsteady).toBe(false)
    expect(cat.truncated).toBe(false)
  })

  it('wipes everything: rows, files, empty packs, and never the takedown fingerprints', async () => {
    const takedownsBefore = structuredClone(db.takedowns)
    const sourcesBefore = structuredClone(db.sources)
    const p = await plan()
    const files = p.selected.map((r) => `stickers/${r.file_path}`)
    expect(files.every((f) => db.objects.has(f))).toBe(true)
    const packTotal = db.packs.length
    const takenDownPacks = db.packs.filter((x) => x.status === 'taken_down').length

    const result = await runWipe(api, p, { batchSize: 7 })
    expect(result).toMatchObject({ planned: p.selected.length, deleted: p.selected.length, notDeleted: 0, notAttempted: 0, stopped: null, remaining: 0 })
    expect(result.filesRemoved).toBe(p.selected.length)
    expect(result.filesLeft).toEqual([])
    expect(db.stickers).toHaveLength(0)
    expect(files.some((f) => db.objects.has(f))).toBe(false)
    expect(db.packItems).toHaveLength(0)
    expect(db.packs).toHaveLength(takenDownPacks) // every other pack was left empty, so it is gone
    expect(result.packs.removed).toBe(packTotal - takenDownPacks)
    expect(db.takedowns).toEqual(takedownsBefore) // fingerprints untouched
    expect(db.sources).toEqual(sourcesBefore)
    expect(summarize(result).tone).toBe('ok')
  })

  it('keeps rejected and taken-down rows and their files when asked, and the packs that hold them', async () => {
    const keep = db.stickers.filter((s) => s.status === 'rejected' || s.status === 'taken_down')
    const keepFiles = keep.map((s) => `stickers/${s.file_path}`)
    const p = await plan({ keepRejected: true, keepTakenDown: true })
    const result = await runWipe(api, p)
    expect(result.deleted).toBe(p.selected.length)
    expect(db.stickers.map((s) => s.id).sort()).toEqual(keep.map((s) => s.id).sort())
    expect(db.stickers.every((s) => s.status === 'rejected' || s.status === 'taken_down')).toBe(true)
    expect(keepFiles.every((f) => db.objects.has(f))).toBe(true)
    expect(result.remaining).toBe(keep.length)
    const held = new Set(db.packItems.map((i) => i.pack_id))
    for (const pack of db.packs) if (pack.status !== 'taken_down') expect(held.has(pack.id)).toBe(true) // no pack points at nothing
  })

  it('leaves a row that changed to a kept status after it was read', async () => {
    const p = await plan({ keepRejected: true, keepTakenDown: false })
    const late = p.selected.find((r) => r.status === 'published')!
    db.stickers.find((s) => s.id === late.id)!.status = 'rejected' // rejected while the owner was typing
    const result = await runWipe(api, p)
    expect(db.stickers.some((s) => s.id === late.id)).toBe(true)
    expect(result.notDeleted).toBe(1)
    expect(summarize(result).tone).toBe('error')
  })

  it('removes the first sticker alone before the rest', async () => {
    const seen: number[] = []
    const spy: WipeApi = { ...api, stickers: { ...api.stickers, purge: async (ids, st) => { seen.push(ids.length); return api.stickers.purge(ids, st) } } }
    await runWipe(spy, await plan(), { batchSize: 5 })
    expect(seen[0]).toBe(CANARY_SIZE)
    expect(Math.max(...seen.slice(1))).toBeLessThanOrEqual(5)
  })

  it('stops after one sticker when stored files cannot be removed, and says so', async () => {
    const p = await plan()
    const total = p.selected.length
    const denied: WipeApi = { ...api, stickers: { ...api.stickers, removeFiles: async () => [] } }
    const result = await runWipe(denied, p)
    expect(result.stopped).toBe('files_not_removed')
    expect(result.deleted).toBe(CANARY_SIZE)
    expect(result.notAttempted).toBe(total - CANARY_SIZE)
    expect(result.filesLeft).toHaveLength(CANARY_SIZE)
    expect(result.packs.ran).toBe(false)
    expect(db.stickers).toHaveLength(total - CANARY_SIZE)
    const s = summarize(result)
    expect(s.tone).toBe('error')
    expect(s.lines.join(' ')).toContain('still in storage')
  })

  it('stops at a failed batch, leaves later batches untouched, and reports which', async () => {
    const p = await plan()
    let calls = 0
    const flaky: WipeApi = {
      ...api,
      stickers: { ...api.stickers, purge: async (ids, st) => { if (++calls === 3) throw new Error('network down'); return api.stickers.purge(ids, st) } },
    }
    const result = await runWipe(flaky, p, { batchSize: 4 })
    expect(result.stopped).toBe('failed')
    expect(result.failure).toMatchObject({ step: 'Deleting stickers', batch: 3, message: 'network down' })
    expect(result.deleted).toBe(CANARY_SIZE + 4)
    expect(result.notAttempted).toBe(p.selected.length - CANARY_SIZE - 4)
    expect(db.stickers).toHaveLength(p.selected.length - result.deleted)
    expect(result.packs.ran).toBe(false)
    const s = summarize(result)
    expect(s.tone).toBe('error')
    expect(s.headline).toMatch(/Partly done/)
    expect(s.lines.join(' ')).toContain('batch 3 of')
  })

  it('stops cleanly when asked and never reports success for a partial run', async () => {
    const p = await plan()
    let asked = 0
    const result = await runWipe(api, p, { batchSize: 4, shouldStop: () => ++asked > 2 })
    expect(result.stopped).toBe('user')
    expect(result.deleted).toBe(CANARY_SIZE + 4)
    expect(summarize(result).tone).toBe('error')
  })

  it('reports progress as it goes', async () => {
    const seen: number[] = []
    const p = await plan()
    await runWipe(api, p, { batchSize: 10, onProgress: (x) => x.stage === 'stickers' && seen.push(x.done) })
    expect(seen.at(-1)).toBe(p.selected.length)
    expect([...seen].sort((a, b) => a - b)).toEqual(seen)
  })

  it('a pack failure is reported, not hidden', async () => {
    const broken: WipeApi = { ...api, packs: { ...api.packs, deleteMany: async () => { throw new Error('rls') } } }
    const result = await runWipe(broken, await plan())
    expect(result.stopped).toBeNull()
    expect(result.packs.failed).toBeGreaterThan(0)
    const s = summarize(result)
    expect(s.tone).toBe('error')
    expect(s.lines.join(' ')).toContain('Pack clean-up was not complete')
  })

  it('previews how many packs a wipe empties', async () => {
    const p = await plan()
    const before = db.packs.length
    const preview = await previewPacks(api.packs, p.selected)
    expect(preview).toEqual({ remove: before - db.packs.filter((x) => x.status === 'taken_down').length, of: before })
    expect(db.packs).toHaveLength(before) // a preview deletes nothing
    expect(db.stickers.length).toBeGreaterThan(0)
  })
})
