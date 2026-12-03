import { beforeEach, describe, expect, it } from 'vitest'
import { createDemoApi, type Api } from '../api/compose'
import type { DemoDb } from '../api/demo/db'
import { seedDemoDb } from '../api/demo/fixtures'
import {
  ARCHIVE_NOTE, WAITING_STATUSES, hasArchiveNote, packConfirmText, planPackPublish, planStickerPublish, planTotal, runStickerPublish,
  stickerConfirmText, type WaitingSticker,
} from './bulkPublish'

let n = 0
const row = (over: Partial<WaitingSticker> = {}): WaitingSticker => ({
  id: `s${++n}`, kind: 'static', rating: 'general', status: 'draft', bytes: 40_000, emojis: ['😂'], file_path: 'a/b.webp',
  caption: 'cap', description: null, tags: [], source: null, review_note: null, sha256: 'x', updated_at: '2026-12-03T00:00:00Z', ...over,
})
const ids = (rows: WaitingSticker[]) => rows.map((r) => r.id)

describe('archive stamp', () => {
  it('matches the exact note and a comma-joined list containing it, nothing else', () => {
    expect(hasArchiveNote(ARCHIVE_NOTE)).toBe(true)
    expect(hasArchiveNote(`quality_gate:50<60:blurry, ${ARCHIVE_NOTE}`)).toBe(true)
    expect(hasArchiveNote('bulk-archived-2026-12-04')).toBe(false)
    expect(hasArchiveNote(`not-${ARCHIVE_NOTE}`)).toBe(false)
    expect(hasArchiveNote(null)).toBe(false)
  })
})

describe('planStickerPublish', () => {
  it('only draft and held are ever picked up', () => {
    expect(WAITING_STATUSES).toEqual(['draft', 'held'])
    const rows = [row({ status: 'rejected' }), row({ status: 'taken_down' }), row({ status: 'published' }), row({ status: 'draft' }), row({ status: 'held' })]
    const plan = planStickerPublish(rows, [])
    expect(planTotal(plan)).toBe(2)
    expect(plan.skipped).toEqual([])
    expect(plan.archived).toBe(0)
  })

  it('leaves archived rows alone, whatever their status, and counts them', () => {
    const keep = row()
    const archivedDraft = row({ review_note: ARCHIVE_NOTE })
    const archivedHeld = row({ status: 'held', review_note: `x,${ARCHIVE_NOTE}` })
    const plan = planStickerPublish([archivedDraft, keep, archivedHeld], [])
    expect(ids(plan.drafts)).toEqual([keep.id])
    expect(plan.held).toEqual([])
    expect(plan.archived).toBe(2)
  })

  it('routes held rows to the review path and draft rows to setStatus', () => {
    const d = row()
    const h = row({ status: 'held', review_note: 'quality_gate:50<60:blurry' })
    const plan = planStickerPublish([d, h], [])
    expect(ids(plan.drafts)).toEqual([d.id])
    expect(ids(plan.held)).toEqual([h.id])
  })

  it('never lets the hard publish rules through', () => {
    const rows = [
      row({ source: { nsfw: 'explicit', minors: false, real_person: false, public_figure: null } as WaitingSticker['source'] }),
      row({ rating: 'adult', source: { nsfw: 'none', minors: true, real_person: false, public_figure: null } as WaitingSticker['source'] }),
      row({ caption: 'Amitabh Bachchan meme' }),
      row({ emojis: [] }),
      row({ bytes: 200_000 }),
      row(),
    ]
    const plan = planStickerPublish(rows, ['Amitabh Bachchan'])
    expect(planTotal(plan)).toBe(1)
    expect(plan.skipped).toHaveLength(5)
  })

  it('never bulk-publishes a private clip waiting for review — draft or held', () => {
    // A clip is in clip-review/ only because its whole length was NOT safety-checked (poster-frame-only, or the
    // owner set clip_review="always"). It must be reviewed one at a time, never waved through in bulk.
    const draftClip = row({ kind: 'animated', file_path: 'clip-review/x.webp', review_note: 'clip_review_required', bytes: 300_000 })
    const heldClip = row({ kind: 'animated', status: 'held', file_path: 'clip-review/y.webp', bytes: 300_000 })
    const plan = planStickerPublish([draftClip, heldClip], [])
    expect(planTotal(plan)).toBe(0)
    expect(plan.drafts).toHaveLength(0)
    expect(plan.held).toHaveLength(0)
    expect(plan.skipped.map((s) => s.id).sort()).toEqual([draftClip.id, heldClip.id].sort())
    // and the owner is pointed at the per-clip review, not told it was already published
    expect(plan.skipped.flatMap((s) => s.reasons).join(' ')).toMatch(/review the complete animation/i)
  })

  it('ignores duplicates and states the exact count in the confirmation', () => {
    const a = row()
    const plan = planStickerPublish([a, a, row({ review_note: ARCHIVE_NOTE })], [])
    expect(planTotal(plan)).toBe(1)
    expect(stickerConfirmText(plan)).toContain('Publish 1 sticker now?')
    expect(stickerConfirmText(plan)).toContain('1 archived sticker stays archived')
  })
})

describe('planPackPublish', () => {
  it('takes only draft packs with enough live stickers', () => {
    const plan = planPackPublish([
      { id: 'a', status: 'draft', sticker_count: 5 }, { id: 'b', status: 'draft', sticker_count: 2 },
      { id: 'c', status: 'archived', sticker_count: 9 }, { id: 'd', status: 'taken_down', sticker_count: 9 },
      { id: 'e', status: 'published', sticker_count: 9 }, { id: 'a', status: 'draft', sticker_count: 5 },
    ])
    expect(plan).toEqual({ publish: ['a'], thin: 1 })
    expect(packConfirmText(plan)).toContain('Publish 1 draft pack now?')
  })
})

describe('runStickerPublish against the demo API', () => {
  let db: DemoDb
  let api: Api
  beforeEach(() => {
    db = seedDemoDb({ now: new Date('2026-11-05T09:30:00Z') })
    api = createDemoApi(db)
  })

  it('publishes waiting rows, keeps archived, rejected and taken-down rows exactly as they were', async () => {
    const waiting = db.stickers.filter((s) => s.status === 'draft' || s.status === 'held')
    const archived = waiting.slice(0, 3)
    for (const s of archived) s.review_note = ARCHIVE_NOTE
    const untouched = db.stickers.filter((s) => s.status === 'rejected' || s.status === 'taken_down').map((s) => [s.id, s.status] as const)
    expect(untouched.length).toBeGreaterThan(0)

    const all = await api.stickers.list({ status: WAITING_STATUSES, sort: 'created' }, { offset: 0, limit: 1000 })
    const plan = planStickerPublish(all.rows, db.protectedPeople.map((p) => p.name))
    expect(plan.archived).toBe(3)
    const summary = await runStickerPublish(api.stickers, plan)

    expect(summary.published).toBe(planTotal(plan))
    expect(summary.failed).toBeNull()
    for (const s of archived) expect(db.stickers.find((x) => x.id === s.id)).toMatchObject({ status: s.status, review_note: ARCHIVE_NOTE })
    for (const [id, status] of untouched) expect(db.stickers.find((x) => x.id === id)?.status).toBe(status)
    for (const r of [...plan.drafts, ...plan.held]) expect(db.stickers.find((x) => x.id === r.id)?.status).toBe('published')
  })
})
