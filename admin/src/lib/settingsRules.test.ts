import { describe, expect, it } from 'vitest'
import { createDemoApi } from '../api/compose'
import { emptyDemoDb } from '../api/demo/db'
import { seedDemoDb } from '../api/demo/fixtures'
import { mergeSettings } from '../api/settings'
import { DEFAULT_SETTINGS, type PacksSetting } from '../api/types'
import { AUTO_HIDE_MAX, WEEKLY_MIN_FLOOR, moderationError, packsError, policyChoice, publishAt, stickerFitError } from './settingsRules'

const at = '2026-12-09T06:00:00.000Z'

describe('settings defaults (owner decisions of 9 Dec 2026)', () => {
  it('hides after 3 reports, makes a pack public at 12, takes at most 15, weekly release off, smallest weekly pack 6', () => {
    expect(DEFAULT_SETTINGS.moderation).toEqual({ auto_hide_reports: 3 })
    expect(DEFAULT_SETTINGS.packs).toEqual({ publish_at: 12, max_size: 15, weekly: false, weekly_min: 6 })
  })

  it('publishes celebrities and politics by default and keeps only the switches that still do something', () => {
    expect(DEFAULT_SETTINGS.publish_policy).toEqual({ adult_lane: true, celebrities: 'publish', politics: 'publish', gaali_captions: 'masked' })
    expect(DEFAULT_SETTINGS.recipes).toEqual({ motion: false, clip: true })
  })

  it('uses the defaults when the rows are missing', () => {
    const merged = mergeSettings([])
    expect(merged.moderation.auto_hide_reports).toBe(3)
    expect(merged.packs).toEqual({ publish_at: 12, max_size: 15, weekly: false, weekly_min: 6 })
    expect(merged.updated_at.moderation).toBeUndefined()
    expect(merged.updated_at.packs).toBeUndefined()
  })

  it('are valid as they are', () => {
    expect(moderationError(DEFAULT_SETTINGS.moderation)).toBeNull()
    expect(packsError(DEFAULT_SETTINGS.packs)).toBeNull()
  })

  it('load from a fresh demo install and from the seeded demo', async () => {
    for (const db of [emptyDemoDb(), seedDemoDb({ now: new Date(at) })]) {
      const s = await createDemoApi(db).settings.load()
      expect(s.moderation).toEqual({ auto_hide_reports: 3 })
      expect(s.packs).toEqual({ publish_at: 12, max_size: 15, weekly: false, weekly_min: 6 })
      expect(s.publish_policy).toMatchObject({ celebrities: 'publish', politics: 'publish' })
    }
  })
})

describe('stored rows from before 9 Dec', () => {
  it('read a stored "review" as Publish, keep Never, and treat anything else as Publish', () => {
    expect(policyChoice('review')).toBe('publish')
    expect(policyChoice('block')).toBe('block')
    expect(policyChoice('publish')).toBe('publish')
    for (const junk of [undefined, null, '', 'BLOCK', 1, {}]) expect(policyChoice(junk)).toBe('publish')
    const merged = mergeSettings([{ key: 'publish_policy', value: { celebrities: 'review', politics: 'block' }, updated_at: at }])
    expect(merged.publish_policy).toMatchObject({ celebrities: 'publish', politics: 'block', adult_lane: true })
    // A row saved before politics existed reads as Publish too.
    expect(mergeSettings([{ key: 'publish_policy', value: { celebrities: 'block' }, updated_at: at }]).publish_policy)
      .toMatchObject({ celebrities: 'block', politics: 'publish' })
  })

  it('keep fields the admin no longer edits, so saving a card writes them back unchanged', () => {
    const merged = mergeSettings([
      { key: 'publish_policy', value: { auto_publish: false, min_quality: 6, require_review_sites: ['pinterest'], celebrities: 'review' }, updated_at: at },
      { key: 'packs', value: { series_min: 8 }, updated_at: at },
      { key: 'moderation', value: { auto_hide_reports: 5 }, updated_at: at },
    ])
    expect(merged.publish_policy).toEqual({
      adult_lane: true, celebrities: 'publish', politics: 'publish', gaali_captions: 'masked', auto_publish: false, min_quality: 6, require_review_sites: ['pinterest'],
    })
    // The live packs row only had series_min: the new sizes come from the defaults, series_min rides along.
    expect(merged.packs).toEqual({ publish_at: 12, max_size: 15, weekly: false, weekly_min: 6, series_min: 8 })
    // A stored threshold is shown as it is (the live row was seeded with 5); only a missing one reads as 3.
    expect(merged.moderation.auto_hide_reports).toBe(5)
    expect(merged.updated_at.packs).toBe(at)
  })

  it('round-trip through the demo store', async () => {
    const api = createDemoApi(seedDemoDb({ now: new Date(at) }))
    const s = await api.settings.load()
    await api.settings.save('moderation', { auto_hide_reports: 0 })
    await api.settings.save('packs', { ...s.packs, publish_at: 10, weekly: true })
    const again = await api.settings.load()
    expect(again.moderation.auto_hide_reports).toBe(0)
    expect(again.packs).toEqual({ publish_at: 10, max_size: 15, weekly: true, weekly_min: 6 })
    expect(publishAt(again.packs)).toBe(10)
  })
})

describe('moderation row', () => {
  it('takes a whole number from 0 (off) to the database limit', () => {
    for (const n of [0, 1, 3, AUTO_HIDE_MAX]) expect(moderationError({ auto_hide_reports: n })).toBeNull()
    for (const n of [-1, 2.5, AUTO_HIDE_MAX + 1, Number.NaN]) expect(moderationError({ auto_hide_reports: n })).toMatch(/whole number/)
    expect(moderationError({ auto_hide_reports: '3' as unknown as number })).toMatch(/whole number/)
  })
})

describe('packs row', () => {
  const ok: PacksSetting = DEFAULT_SETTINGS.packs

  it('keeps pack sizes inside WhatsApp\'s 3 to 30', () => {
    expect(packsError({ ...ok, publish_at: 3, weekly_min: 3 })).toBeNull()
    expect(packsError({ ...ok, publish_at: 30, max_size: 30 })).toBeNull()
    expect(packsError({ ...ok, publish_at: 2 })).toMatch(/Make a pack public at/)
    expect(packsError({ ...ok, publish_at: 12.5 })).toMatch(/Make a pack public at/)
    expect(packsError({ ...ok, max_size: 31 })).toMatch(/Most stickers in a pack/)
    expect(packsError({ ...ok, max_size: Number.NaN })).toMatch(/Most stickers in a pack/)
  })

  it('never takes fewer stickers than the number that makes a pack public', () => {
    expect(packsError({ ...ok, publish_at: 12, max_size: 12 })).toBeNull()
    expect(packsError({ ...ok, publish_at: 12, max_size: 11 })).toMatch(/cannot be lower/)
  })

  it('keeps the smallest weekly pack at 3 or more, and no bigger than the public size', () => {
    expect(WEEKLY_MIN_FLOOR).toBe(3)
    expect(packsError({ ...ok, weekly_min: 3 })).toBeNull()
    expect(packsError({ ...ok, weekly_min: 12 })).toBeNull()
    expect(packsError({ ...ok, weekly_min: 2 })).toMatch(/Smallest weekly pack/)
    expect(packsError({ ...ok, weekly_min: 13 })).toMatch(/Smallest weekly pack/)
    expect(packsError({ ...ok, weekly: 'yes' as unknown as boolean })).toMatch(/on or off/)
  })

  it('reads the public size for the Packs page, falling back to 12 for a value out of range', () => {
    expect(publishAt(ok)).toBe(12)
    expect(publishAt({ publish_at: 9 })).toBe(9)
    for (const bad of [0, 2, 31, 7.5, Number.NaN]) expect(publishAt({ publish_at: bad })).toBe(12)
    expect(publishAt(undefined)).toBe(12)
    expect(publishAt({})).toBe(12)
  })
})

describe('stickerFitError', () => {
  const ok = { min_score: 5, stock_min_score: 8, max_words: 12, min_letters: 5 }
  it('accepts the defaults and the off value, and refuses what the worker would change', () => {
    expect(stickerFitError(ok)).toBeNull()
    expect(stickerFitError({ ...ok, min_letters: 0 })).toBeNull()
    for (const bad of [{ min_score: 11 }, { stock_min_score: -1 }, { max_words: 0 }, { min_letters: 21 }, { min_letters: Number.NaN }]) {
      expect(stickerFitError({ ...ok, ...bad })).not.toBeNull()
    }
  })
})
